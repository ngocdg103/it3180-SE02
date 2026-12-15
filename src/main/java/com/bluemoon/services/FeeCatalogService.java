package com.bluemoon.services;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import com.bluemoon.models.FeeCatalog.*;
import com.bluemoon.views.FeeCatalogGateway;
import com.bluemoon.views.FeeCatalogGateway.*;
import com.bluemoon.services.CatalogExportJournal.*;
import java.io.IOException;
import java.nio.file.*;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Session-bound real gateway. No production registration. A pending journal blocks fresh exports. */
public final class FeeCatalogService implements FeeCatalogGateway,AutoCloseable {
    interface Audit {
        void append(Entry request,AuditOutcome outcome) throws Exception;
        boolean hasStarted(Entry request) throws Exception;
        Set<UUID> unfinished(Account viewer) throws Exception;
    }
    @FunctionalInterface interface Faults {void at(Point point) throws IOException;}
    enum Point { BEFORE_INTENT, AFTER_INTENT, AFTER_STARTED, AFTER_STAGE_CREATE, AFTER_STAGE_WRITE,
        AFTER_READY, BEFORE_RENAME, AFTER_RENAME, AFTER_PUBLISHED, BEFORE_SUCCESS, AFTER_SUCCESS, AFTER_COMPLETE }
    @FunctionalInterface interface Publisher {void move(Path from,Path to) throws IOException;}
    public enum RecoveryState { COMPLETE, FAILED, NEEDS_RECONCILIATION }
    public record Recovery(UUID requestId,RecoveryState state) { }
    /** Unlike export results, this diagnostic report retains unresolved request ids on SYSTEM_ERROR. */
    public record Reconciliation(Outcome outcome,List<Recovery> data) {
        public Reconciliation {data=List.copyOf(data);}
    }
    private final FeeCatalogRepository repository;
    private final Path journalRoot;
    private final Audit audit;
    private final Faults faults;
    private final Publisher publisher;
    private final Account actor;
    private final long session;
    private final AutoCloseable subscription;
    private final Map<UUID,Snapshot> previews=new ConcurrentHashMap<>();
    // Ordered by request start: a late JDBC response cannot resurrect an older preview.
    private long previewGeneration;
    private volatile boolean closed;
    public FeeCatalogService(DatabaseConnection connections,Path journalRoot){
        this(new FeeCatalogDAO(connections),journalRoot,new CatalogExportAudit(connections,Clock.systemUTC()),p->{},(from,to)->CatalogAtomicMove.move(from,to,false));
    }
    FeeCatalogService(FeeCatalogRepository repository,Path journalRoot,Audit audit,Faults faults,Publisher publisher){
        this.repository=Objects.requireNonNull(repository);this.journalRoot=Objects.requireNonNull(journalRoot);
        this.audit=Objects.requireNonNull(audit);this.faults=Objects.requireNonNull(faults);this.publisher=Objects.requireNonNull(publisher);
        actor=SessionContext.getCurrentUser().orElse(null);session=SessionContext.sessionIdFor(actor);
        subscription=SessionContext.addListener(a->{if(!allowed())previews.clear();});
    }
    private boolean allowed(){return !closed&&SessionContext.currentAccountForSession(session).map(a->a.role()==Role.ADMIN||a.role()==Role.ACCOUNTANT).orElse(false);}
    private void require() throws Denied {if(!allowed())throw new Denied();}
    private static final class Denied extends Exception { }
    @Override public Result<Preview> preview(Filter filter){
        final long generation;
        synchronized(SessionContext.class){if(!allowed())return Result.failure(Outcome.DENIED);previews.clear();generation=++previewGeneration;}
        if(javafx.application.Platform.isFxApplicationThread())return Result.failure(Outcome.SYSTEM_ERROR);
        if(filter==null)return Result.failure(Outcome.VALIDATION_ERROR);
        try{
            var snapshot=repository.preview(filter);
            synchronized(SessionContext.class){require();if(generation!=previewGeneration)return Result.failure(Outcome.STALE_PREVIEW);var token=UUID.randomUUID();previews.put(token,snapshot);return Result.success(new Preview(token,snapshot));}
        }catch(Denied denied){return Result.failure(Outcome.DENIED);}catch(Exception failure){return Result.failure(Outcome.SYSTEM_ERROR);}
    }
    @Override public void discardPreview(UUID token){synchronized(SessionContext.class){if(token!=null)previews.remove(token);}}
    @Override public Result<Integer> export(ExportRequest request){
        if(!allowed())return Result.failure(Outcome.DENIED);
        if(javafx.application.Platform.isFxApplicationThread())return Result.failure(Outcome.SYSTEM_ERROR);
        if(request==null)return Result.failure(Outcome.VALIDATION_ERROR);
        var snapshot=previews.get(request.previewToken());if(snapshot==null)return Result.failure(Outcome.STALE_PREVIEW);
        try{
            new Metadata(request.metadata().recipient(),request.metadata().purpose());snapshot.select(request.codes());
            Path input=request.target().toAbsolutePath().normalize();
            if(input.getFileName()==null||!input.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".csv"))return Result.failure(Outcome.VALIDATION_ERROR);
            require();Path target=input.getParent().toRealPath().resolve(input.getFileName());
            if(Files.exists(target,LinkOption.NOFOLLOW_LINKS))return Result.failure(Outcome.SYSTEM_ERROR);
            // Serialize attempts across all Service instances sharing this journal (process + filesystem lock).
            require();try(var journal=new CatalogExportJournal(journalRoot)){
                var entries=journal.entries();
                require();
                if(entries.stream().anyMatch(e->e.state()!=State.COMPLETE&&e.state()!=State.FAILED)
                    ||!audit.unfinished(actor).isEmpty())return Result.failure(Outcome.SYSTEM_ERROR);
                require();var rows=repository.selectedIfUnchanged(snapshot,request.codes());
                require();if(!previews.containsKey(request.previewToken()))throw new Denied();
                byte[] bytes=FeeCatalogCsv.serialize(rows);UUID id=UUID.randomUUID();
                var entry=new Entry(id,actor,session,rows.size(),target,target.getParent().resolve(".bluemoon-catalog-"+id),CatalogExportJournal.hash(bytes),"",State.INTENT);
                boolean started=false;
                try{
                    faults.at(Point.BEFORE_INTENT);require();journal.save(entry);faults.at(Point.AFTER_INTENT);
                    require();audit.append(entry,AuditOutcome.STARTED);started=true;faults.at(Point.AFTER_STARTED);
                    require();entry=entry.state(State.STAGING);journal.save(entry);CatalogExportJournal.privateDirectory(entry.directory());
                    CatalogExportJournal.writeNew(entry.directory().resolve("request.owner"),id.toString().getBytes(java.nio.charset.StandardCharsets.US_ASCII));faults.at(Point.AFTER_STAGE_CREATE);
                    require();CatalogExportJournal.writeNew(entry.stage(),bytes);faults.at(Point.AFTER_STAGE_WRITE);
                    entry=entry.identity(CatalogExportJournal.key(entry.stage())).state(State.READY);journal.save(entry);faults.at(Point.AFTER_READY);
                    entry=entry.state(State.PUBLISHING);journal.save(entry);faults.at(Point.BEFORE_RENAME);
                    synchronized(SessionContext.class){
                        require();if(!previews.containsKey(request.previewToken()))throw new Denied();
                        if(!CatalogExportJournal.matches(entry,entry.stage()))throw new IOException("Stage changed");
                        // No replace, no copy fallback. A live session cannot change during this syscall.
                        publisher.move(entry.stage(),entry.target());
                    }
                    faults.at(Point.AFTER_RENAME);
                    if(Files.exists(entry.stage(),LinkOption.NOFOLLOW_LINKS)||!CatalogExportJournal.matches(entry,entry.target()))throw new IOException("Publish not verified");
                    entry=entry.state(State.PUBLISHED);journal.save(entry);faults.at(Point.AFTER_PUBLISHED);
                    CatalogExportJournal.forceDirectory(target.getParent());
                    faults.at(Point.BEFORE_SUCCESS);audit.append(entry,AuditOutcome.SUCCESS);faults.at(Point.AFTER_SUCCESS);
                    CatalogExportJournal.cleanStage(entry);entry=entry.state(State.COMPLETE);journal.save(entry);faults.at(Point.AFTER_COMPLETE);
                    return allowed()?Result.success(rows.size()):Result.failure(Outcome.SYSTEM_ERROR);
                }catch(Exception failure){
                    // Once rename may have run, never assume failure means no file and never delete target.
                    if(started&&entry.state()!=State.PUBLISHING&&entry.state()!=State.PUBLISHED&&entry.state()!=State.COMPLETE){
                        try{audit.append(entry,AuditOutcome.FAILED);CatalogExportJournal.cleanStage(entry);journal.save(entry.state(State.FAILED));}
                        catch(Exception unresolved){/* Existing durable journal remains pending; reconcile explicitly. */}
                    }
                    return Result.failure(failure instanceof Denied&&entry.state().ordinal()<State.PUBLISHING.ordinal()?Outcome.DENIED:Outcome.SYSTEM_ERROR);
                }finally{previews.remove(request.previewToken());}
            }
        }catch(FeeCatalogRepository.StaleCatalogException stale){previews.remove(request.previewToken());return Result.failure(Outcome.STALE_PREVIEW);}
        catch(SelectionNotFoundException missing){previews.remove(request.previewToken());return Result.failure(Outcome.NOT_FOUND);}
        catch(Denied denied){return Result.failure(Outcome.DENIED);}
        catch(IllegalArgumentException invalid){return Result.failure(Outcome.VALIDATION_ERROR);}
        catch(Exception failure){return Result.failure(Outcome.SYSTEM_ERROR);}
    }
    /** No auto-publish, no final-file deletion. Recovery records expose only request ids + state. */
    public Reconciliation reconcile(){
        if(!allowed())return new Reconciliation(Outcome.DENIED,List.of());
        if(javafx.application.Platform.isFxApplicationThread())return new Reconciliation(Outcome.SYSTEM_ERROR,List.of());
        try(var journal=new CatalogExportJournal(journalRoot)){
            var results=new ArrayList<Recovery>();
            boolean hiddenPending=false;
            var entries=journal.entries();var known=new HashSet<UUID>();entries.forEach(e->known.add(e.id()));
            require();
            for(var orphan:audit.unfinished(actor))if(!known.contains(orphan))results.add(new Recovery(orphan,RecoveryState.NEEDS_RECONCILIATION));
            for(var entry:entries){
                require();if(actor.role()!=Role.ADMIN&&entry.actor().userId()!=actor.userId()){
                    if(entry.state()!=State.COMPLETE&&entry.state()!=State.FAILED)hiddenPending=true;
                    continue;
                }
                if(entry.state()==State.COMPLETE||entry.state()==State.FAILED){results.add(new Recovery(entry.id(),entry.state()==State.COMPLETE?RecoveryState.COMPLETE:RecoveryState.FAILED));continue;}
                try{
                    boolean stage=Files.exists(entry.stage(),LinkOption.NOFOLLOW_LINKS),target=Files.exists(entry.target(),LinkOption.NOFOLLOW_LINKS);
                    boolean published=!entry.fileKey().isEmpty()&&!stage&&CatalogExportJournal.matches(entry,entry.target());
                    if(entry.state()!=State.INTENT&&!audit.hasStarted(entry)){
                        journal.save(entry.state(State.UNKNOWN));results.add(new Recovery(entry.id(),RecoveryState.NEEDS_RECONCILIATION));continue;
                    }
                    if(published){audit.append(entry,AuditOutcome.SUCCESS);CatalogExportJournal.cleanStage(entry);journal.save(entry.state(State.COMPLETE));results.add(new Recovery(entry.id(),RecoveryState.COMPLETE));}
                    else if(entry.state().ordinal()<State.PUBLISHING.ordinal()||stage&&!entry.fileKey().isEmpty()&&CatalogExportJournal.matches(entry,entry.stage())){
                        audit.append(entry,AuditOutcome.STARTED);audit.append(entry,AuditOutcome.FAILED);CatalogExportJournal.cleanStage(entry);journal.save(entry.state(State.FAILED));results.add(new Recovery(entry.id(),RecoveryState.FAILED));
                    }else{journal.save(entry.state(State.UNKNOWN));results.add(new Recovery(entry.id(),RecoveryState.NEEDS_RECONCILIATION));}
                }catch(Exception unresolved){results.add(new Recovery(entry.id(),RecoveryState.NEEDS_RECONCILIATION));}
            }return new Reconciliation(hiddenPending||results.stream().anyMatch(r->r.state()==RecoveryState.NEEDS_RECONCILIATION)?Outcome.SYSTEM_ERROR:Outcome.SUCCESS,results);
        }catch(Denied denied){return new Reconciliation(Outcome.DENIED,List.of());}catch(Exception failure){return new Reconciliation(Outcome.SYSTEM_ERROR,List.of());}
    }
    @Override public void close(){synchronized(SessionContext.class){closed=true;previews.clear();}try{subscription.close();}catch(Exception ignored){}}
}
