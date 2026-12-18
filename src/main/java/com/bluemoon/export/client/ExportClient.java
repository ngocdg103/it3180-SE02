package com.bluemoon.export.client;

import com.bluemoon.export.*;
import com.bluemoon.export.ExportContract.*;
import com.bluemoon.models.*;
import com.bluemoon.models.FeeCatalog.*;
import javax.net.ssl.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.io.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

/** Desktop HTTPS adapter. Only endpoint, opaque token and metadata journal; no JDBC or backend credentials. */
public final class ExportClient implements AutoCloseable {
    private final URI endpoint;
    private final HttpClient http;
    private volatile String token;
    private AutoCloseable localBinding;
    private final Path journal;
    private final ScheduledExecutorService deadlines=Executors.newSingleThreadScheduledExecutor(r->{var t=new Thread(r,"export-download-deadline");t.setDaemon(true);return t;});
    public record Pending(String id,String fingerprint){}
    public record Preview(String token,Snapshot snapshot){}
    public ExportClient(URI endpoint,SSLContext tls,Path journal)throws IOException {
        if(!"https".equals(endpoint.getScheme())||endpoint.getUserInfo()!=null||endpoint.getQuery()!=null)throw new IllegalArgumentException("HTTPS endpoint required");
        this.endpoint=endpoint;this.journal=journal.toAbsolutePath();Files.createDirectories(this.journal);
        if(Files.isSymbolicLink(this.journal))throw new IOException("Private directory required");
        if(Files.getFileStore(this.journal).supportsFileAttributeView("posix"))Files.setPosixFilePermissions(this.journal,java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
        else {
            var view=Files.getFileAttributeView(this.journal,java.nio.file.attribute.AclFileAttributeView.class);
            if(view==null)throw new IOException("Private directory unavailable");
            var owner=Files.getOwner(this.journal);view.setAcl(List.of(java.nio.file.attribute.AclEntry.newBuilder().setType(java.nio.file.attribute.AclEntryType.ALLOW).setPrincipal(owner).setPermissions(EnumSet.allOf(java.nio.file.attribute.AclEntryPermission.class)).setFlags(java.nio.file.attribute.AclEntryFlag.FILE_INHERIT,java.nio.file.attribute.AclEntryFlag.DIRECTORY_INHERIT).build()));
        }
        http=HttpClient.newBuilder().sslContext(tls).connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();
    }
    private Reply call(String method,String path,Map<String,String> fields)throws Exception {
        return call(method,path,fields,token);
    }
    private Reply call(String method,String path,Map<String,String> fields,String credential)throws Exception {
        if(javafx.application.Platform.isFxApplicationThread())throw new IllegalStateException("Network work must be off FX");
        var request=HttpRequest.newBuilder(endpoint.resolve(path)).timeout(Duration.ofSeconds(30)).header("Content-Type",ExportWire.MIME);
        if(credential!=null)request.header("Authorization","Bearer "+credential);
        request.method(method,fields==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofByteArray(ExportWire.encode(fields)));
        var response=http.send(request.build(),HttpResponse.BodyHandlers.ofInputStream());
        try(var body=response.body()){
            var data=new HashMap<>(ExportWire.decode(body,1048576));String outcome=data.remove("outcome");return new Reply(Outcome.valueOf(outcome),data);
        }
    }
    private static Map<String,String> success(Reply r)throws Rejected {if(r.outcome()!=Outcome.SUCCESS)throw new Rejected(r.outcome());return r.data();}
    public Account login(String username,String password)throws Exception {
        if(localBinding!=null){localBinding.close();localBinding=null;}if(token!=null)logout();
        token=null;var r=success(call("POST","/session",Map.of("username",username,"password",password)));token=r.get("token");
        return new Account(Long.parseLong(r.get("id")),r.get("username"),r.get("name"),Role.valueOf(r.get("role")));
    }
    /** Exchanges an active core Auth session for a server-minted export token without prompting for password again. */
    public Account authorizeFromCoreSession(com.bluemoon.services.RemoteAuthenticationService coreAuth)throws Exception {
        if(javafx.application.Platform.isFxApplicationThread())throw new IllegalStateException("Network work must be off FX");
        Objects.requireNonNull(coreAuth,"coreAuth");
        if(localBinding!=null){localBinding.close();localBinding=null;}if(token!=null)logout();
        token=null;
        Account initialAccount=com.bluemoon.services.SessionContext.getCurrentUser().orElse(null);
        long initialSessionId=com.bluemoon.services.SessionContext.sessionIdFor(initialAccount);
        if(initialAccount==null||initialSessionId<=0L)throw new Rejected(Outcome.DENIED);
        String minted=coreAuth.mintExportTokenForCurrentSession().orElseThrow(()->new Rejected(Outcome.DENIED));
        Account current=com.bluemoon.services.SessionContext.currentAccountForSession(initialSessionId).orElse(null);
        if(current==null){
            try{call("DELETE","/session",null,minted);}catch(Exception ignored){}
            throw new Rejected(Outcome.DENIED);
        }
        token=minted;
        bindToDesktopSession(initialSessionId);
        Account verified=com.bluemoon.services.SessionContext.currentAccountForSession(initialSessionId).orElse(null);
        if(verified==null){
            if(localBinding!=null){localBinding.close();localBinding=null;}
            try{call("DELETE","/session",null,minted);}catch(Exception ignored){}
            token=null;
            throw new Rejected(Outcome.DENIED);
        }
        return verified;
    }
    public void bindToDesktopSession()throws Exception {
        long session=com.bluemoon.services.SessionContext.sessionIdFor(com.bluemoon.services.SessionContext.getCurrentUser().orElse(null));
        bindToDesktopSession(session);
    }
    private void bindToDesktopSession(long session)throws Exception {
        if(localBinding!=null)localBinding.close();
        String original=token;
        localBinding=com.bluemoon.services.SessionContext.addListener(account->{
            if(com.bluemoon.services.SessionContext.currentAccountForSession(session).isEmpty()&&Objects.equals(original,token)){
                token=null;var thread=new Thread(()->{try{call("DELETE","/session",null,original);}catch(Exception ignored){}},"managed-session-revoke");thread.setDaemon(true);thread.start();
            }
        });
    }
    public Preview preview(Filter filter)throws Exception {var r=success(call("POST","/catalog/previews",ExportWire.filter(filter)));return new Preview(r.get("preview"),new Snapshot(filter,ExportWire.rows(r.get("rows"))));}
    public void invalidate()throws Exception {success(call("DELETE","/catalog/previews",null));}
    /** Capture the original bearer now: a closing old view must never invalidate a later login. */
    public Runnable previewInvalidation(){String original=token;return ()->{if(original!=null)try{success(call("DELETE","/catalog/previews",null,original));}catch(Exception ignored){}};}
    public Pending pending(String preview,List<String> codes,Metadata metadata)throws Exception {
        // Existing unresolved request must be explicitly reconciled, including after desktop restart.
        if(Files.exists(journal.resolve("pending.properties")))throw new Rejected(Outcome.UNKNOWN);
        String id=UUID.randomUUID().toString();var fields=creation(id,preview,codes,metadata);String fp=canonical(fields);
        var props=new Properties();props.setProperty("id",id);props.setProperty("fingerprint",fp);props.setProperty("endpoint",endpoint.toString());
        Path target=journal.resolve("pending.properties");var bytes=new ByteArrayOutputStream();props.store(bytes,"Managed export metadata only; no token/recipient/purpose/payload");
        boolean created=false;
        try(var channel=java.nio.channels.FileChannel.open(target,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)){
            created=true;
            var data=java.nio.ByteBuffer.wrap(bytes.toByteArray());while(data.hasRemaining())channel.write(data);channel.force(true);
        }catch(IOException failure){if(created)Files.deleteIfExists(target);throw failure;} // No network request has been submitted yet.
        return new Pending(id,fp);
    }
    private static Map<String,String> creation(String id,String preview,List<String> codes,Metadata metadata){return Map.of("id",id,"preview",preview,"codes",String.join(",",new TreeSet<>(codes)),"recipient",metadata.recipient(),"purpose",metadata.purpose());}
    public static String canonical(Map<String,String> fields)throws IOException {return HexFormat.of().formatHex(ExportCsv.sha().digest(ExportWire.encode(new TreeMap<>(fields))));}
    public Reply create(Pending pending,String preview,List<String> codes,Metadata metadata){
        try{var fields=new HashMap<>(creation(pending.id(),preview,codes,metadata));if(!canonical(fields).equals(pending.fingerprint()))return new Reply(Outcome.CONFLICT,Map.of());fields.put("fingerprint",pending.fingerprint());var reply=call("POST","/exports",fields);terminal(pending,reply);return reply;}
        catch(Exception failure){return new Reply(Outcome.UNKNOWN,Map.of("id",pending.id()));}
    }
    public Optional<Pending> pending()throws IOException {
        Path file=journal.resolve("pending.properties");if(!Files.exists(file))return Optional.empty();var p=new Properties();try(var in=Files.newInputStream(file)){p.load(in);}
        if(!endpoint.toString().equals(p.getProperty("endpoint")))throw new IOException("Pending request belongs to another backend");return Optional.of(new Pending(p.getProperty("id"),p.getProperty("fingerprint")));
    }
    public Reply resolve(Pending pending)throws Exception {var r=call("POST","/exports/"+UUID.fromString(pending.id()) ,Map.of("fingerprint",pending.fingerprint()));terminal(pending,r);return r;}
    private void terminal(Pending pending,Reply reply)throws IOException {
        if(reply.outcome()==Outcome.SUCCESS&&Set.of("COMMITTED","FAILED","DELETED","EXPIRED").contains(reply.data().get("state"))&&pending().map(p->p.id().equals(pending.id())).orElse(false))Files.deleteIfExists(journal.resolve("pending.properties"));
        // NOT_FOUND/read miss is deliberately not considered rollback or permission to create a new UUID.
    }
    public Reply ownRequests()throws Exception{return call("GET","/exports",null);}
    public Reply delete(String id)throws Exception{return call("DELETE","/exports/"+UUID.fromString(id),Map.of("confirmed","true"));}
    public void download(String id,Path chosenTarget)throws Exception {
        if(javafx.application.Platform.isFxApplicationThread())throw new IllegalStateException("Network work must be off FX");
        String current=token;if(current==null)throw new Rejected(Outcome.DENIED);
        var request=HttpRequest.newBuilder(endpoint.resolve("/exports/"+UUID.fromString(id)+"/content")).timeout(Duration.ofSeconds(30)).header("Authorization","Bearer "+current).GET().build();
        var response=http.send(request,HttpResponse.BodyHandlers.ofInputStream());
        if(response.statusCode()!=200){try(var body=response.body()){var fields=ExportWire.decode(body,1048576);throw new Rejected(Outcome.valueOf(fields.get("outcome")));}}
        long expected=response.headers().firstValueAsLong("Content-Length").orElseThrow();if(expected<1||expected>ExportContract.MAX_BYTES){response.body().close();throw new IOException("Download limit");}
        Path target=chosenTarget.toAbsolutePath();if(Files.exists(target)){response.body().close();throw new IOException("Target exists");}
        // Local download is user-authorized and only receives already committed gateway bytes.
        Path stage=Files.createTempFile(journal,"download-",".part");
        var timer=deadlines.schedule(()->{try{response.body().close();}catch(IOException ignored){}},30,TimeUnit.SECONDS);
        try{
            var hash=ExportCsv.sha();long total=0;
            try(var in=response.body();var out=Files.newOutputStream(stage)){
                byte[] b=new byte[ExportContract.CHUNK];int n;
                while((n=in.read(b))!=-1){if(Thread.currentThread().isInterrupted()||!Objects.equals(current,token))throw new Rejected(Outcome.DENIED);if(total+n>expected)throw new IOException("Download limit");hash.update(b,0,n);out.write(b,0,n);total+=n;}
            }
            if(total!=expected||!HexFormat.of().formatHex(hash.digest()).equals(response.headers().firstValue("X-Export-SHA256").orElse("")))throw new IOException("Incomplete download");
            String lease=response.headers().firstValue("X-Export-Transfer").orElseThrow();
            Reply delivered=null;
            for(int attempt=0;attempt<4;attempt++){delivered=call("POST","/exports/"+id+"/delivery",Map.of("lease",lease));if(delivered.outcome()!=Outcome.UNKNOWN)break;Thread.sleep(50);}
            success(delivered);if(!Objects.equals(current,token))throw new Rejected(Outcome.DENIED);
            Files.move(stage,target); // no REPLACE_EXISTING; never overwrite a race winner.
        }finally{timer.cancel(false);Files.deleteIfExists(stage);}
    }
    public void logout()throws Exception {try{if(token!=null){var reply=call("DELETE","/session",null);if(reply.outcome()!=Outcome.DENIED)success(reply);}}finally{token=null;}}
    public void close(){try{if(localBinding!=null)localBinding.close();logout();}catch(Exception ignored){}deadlines.shutdownNow();}
}
