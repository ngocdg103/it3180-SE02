package com.bluemoon.export.backend;

import com.bluemoon.auth.TrustedAuthHttpServer;
import com.bluemoon.export.*;
import com.bluemoon.export.ExportContract.*;
import static com.bluemoon.export.ExportContract.Outcome.*;
import com.bluemoon.services.AuthStatus;
import com.bluemoon.services.TrustedAuthBackendService;
import com.sun.net.httpserver.*;
import javax.net.ssl.*;
import java.net.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** HTTPS-only standalone API; no static content handler and no filesystem payload API. */
public final class ExportHttpServer implements AutoCloseable {
    private final HttpsServer server;
    private final ThreadPoolExecutor pool=new ThreadPoolExecutor(8,24,30,TimeUnit.SECONDS,new ArrayBlockingQueue<>(32),new ThreadPoolExecutor.AbortPolicy());
    private final ScheduledExecutorService scheduler=Executors.newSingleThreadScheduledExecutor();
    private final Semaphore downloads=new Semaphore(8),logins=new Semaphore(2),coreLogins=new Semaphore(4);
    private final CatalogExportService service;
    private final ExportAuth auth;
    private final BackendLease backend;
    private final TrustedAuthBackendService coreAuth;
    public ExportHttpServer(InetSocketAddress address,SSLContext ssl,BackendLease backend,ExportAuth auth,CatalogExportService service)throws IOException {
        this(address,ssl,backend,auth,service,null);
    }
    public ExportHttpServer(InetSocketAddress address,SSLContext ssl,BackendLease backend,ExportAuth auth,CatalogExportService service,TrustedAuthBackendService coreAuth)throws IOException {
        this.backend=backend;this.auth=auth;this.service=service;this.coreAuth=coreAuth;
        server=HttpsServer.create(address,32);server.setHttpsConfigurator(new HttpsConfigurator(ssl){public void configure(HttpsParameters p){var parameters=getSSLContext().getDefaultSSLParameters();parameters.setProtocols(new String[]{"TLSv1.3","TLSv1.2"});p.setSSLParameters(parameters);}});
        server.setExecutor(pool);server.createContext("/",this::handle);
    }
    public int port(){return server.getAddress().getPort();}
    public void start(){server.start();scheduler.scheduleAtFixedRate(()->{try{backend.check();service.store.reconcileAbandoned();service.store.cleanup();}catch(Exception failure){System.err.println("MANAGED_EXPORT_CLEANUP_RETRY");}},0,15,TimeUnit.MINUTES);}
    private static String bearer(HttpExchange x)throws Rejected {String h=x.getRequestHeaders().getFirst("Authorization");if(h==null||!h.startsWith("Bearer "))throw new Rejected(DENIED);return h.substring(7);}
    private static void fields(Map<String,String> data,String... allowed)throws Rejected {if(!data.keySet().equals(Set.of(allowed)))throw new Rejected(VALIDATION_ERROR);}
    private void handle(HttpExchange x)throws IOException {
        x.getResponseHeaders().set("Cache-Control","no-store");x.getResponseHeaders().set("X-Content-Type-Options","nosniff");
        try{
            backend.check();String path=x.getRequestURI().getPath(),method=x.getRequestMethod();
            if(coreAuth!=null&&(path.startsWith("/auth/")||path.startsWith("/account/"))){
                TrustedAuthHttpServer.handleCoreExchange(x,coreAuth,coreLogins);return;
            }
            if(path.equals("/session")&&method.equals("POST")){
                if(!logins.tryAcquire())throw new Rejected(BUSY);
                try{
                    var data=ExportWire.decode(x.getRequestBody(),8192);fields(data,"username","password");
                    if(coreAuth!=null){
                        var loginResult=coreAuth.login(data.get("username"),data.get("password"));
                        var status=loginResult.authResult().status();
                        if(status==AuthStatus.VALIDATION_ERROR)throw new Rejected(VALIDATION_ERROR);
                        if(status==AuthStatus.SYSTEM_ERROR)throw new Rejected(SYSTEM_ERROR);
                        if(!loginResult.authResult().isSuccess())throw new Rejected(DENIED);
                        var minted=coreAuth.mintExportSession(loginResult.bearerToken());
                        if(!minted.authorized()){
                            try{coreAuth.logout(loginResult.bearerToken());}catch(RuntimeException ignored){}
                            throw new Rejected(DENIED);
                        }
                        var a=minted.account();
                        reply(x,Reply.ok(Map.of("token",minted.exportBearerToken(),"id",Long.toString(a.userId()),"username",a.username(),"name",a.hoTen(),"role",a.role().name())));
                    }else{
                        var login=auth.login(data.get("username"),data.get("password"));var a=login.account();
                        reply(x,Reply.ok(Map.of("token",login.token(),"id",Long.toString(a.userId()),"username",a.username(),"name",a.hoTen(),"role",a.role().name())));
                    }
                }finally{logins.release();}return;
            }
            String token=bearer(x);
            // Authenticate every endpoint, including invalid paths, before reading request data.
            try(var c=service.store.open()){auth.require(c,token,false);}
            if(path.equals("/session")&&method.equals("DELETE")){auth.logout(token);reply(x,Reply.ok(Map.of()));return;}
            if(path.equals("/catalog/previews")&&method.equals("POST")){var d=ExportWire.decode(x.getRequestBody(),8192);fields(d,"date","kind","status");reply(x,service.preview(token,ExportWire.filter(d)));return;}
            if(path.equals("/catalog/previews")&&method.equals("DELETE")){service.invalidate(token);reply(x,Reply.ok(Map.of()));return;}
            if(path.equals("/exports")&&method.equals("POST")){reply(x,service.create(token,ExportWire.decode(x.getRequestBody(),65536)));return;}
            if(path.equals("/exports")&&method.equals("GET")){var text=new StringBuilder();for(var item:service.store.ownRequests(token))text.append(item.get("id")).append(',').append(item.get("state")).append('\n');reply(x,Reply.ok(Map.of("requests",text.toString())));return;}
            var parts=path.split("/",-1);
            if(parts.length>=3&&parts[1].equals("exports")){
                String id=parts[2];ManagedStore.uuid(id);
                if(parts.length==4&&parts[3].equals("content")&&method.equals("GET")){download(x,token,id);return;}
                if(parts.length==4&&parts[3].equals("delivery")&&method.equals("POST")){var d=ExportWire.decode(x.getRequestBody(),4096);fields(d,"lease");reply(x,new Reply(service.store.deliveryCompleted(token,id,d.get("lease"))?SUCCESS:UNKNOWN,Map.of()));return;}
                if(parts.length==3&&method.equals("POST")){var d=ExportWire.decode(x.getRequestBody(),4096);fields(d,"fingerprint");reply(x,service.resolve(token,id,d.get("fingerprint")));return;}
                if(parts.length==3&&method.equals("DELETE")){var d=ExportWire.decode(x.getRequestBody(),4096);fields(d,"confirmed");service.store.delete(token,id,"true".equals(d.get("confirmed")));reply(x,Reply.ok(Map.of()));return;}
            }
            throw new Rejected(NOT_FOUND);
        }catch(Rejected denied){tryReply(x,new Reply(denied.outcome,Map.of()));}
        catch(com.bluemoon.models.FeeCatalog.SelectionNotFoundException missing){tryReply(x,new Reply(NOT_FOUND,Map.of()));}
        catch(IllegalArgumentException|NullPointerException|EOFException invalid){tryReply(x,new Reply(VALIDATION_ERROR,Map.of()));}
        catch(Exception failure){tryReply(x,new Reply(SYSTEM_ERROR,Map.of()));}
        finally{x.close();}
    }
    private void download(HttpExchange x,String token,String id)throws Exception {
        if(!downloads.tryAcquire())throw new Rejected(BUSY);
        ManagedStore.Transfer transfer=null;boolean sent=false;
        try{
            transfer=service.store.beginDownload(token,id);
            x.getResponseHeaders().set("Content-Type","text/csv; charset=utf-8");x.getResponseHeaders().set("Content-Disposition","attachment; filename=fee-catalog.csv");
            x.getResponseHeaders().set("X-Export-SHA256",transfer.entry().digest());x.getResponseHeaders().set("X-Export-Transfer",transfer.lease());
            x.sendResponseHeaders(200,transfer.entry().bytes());sent=true;
            // Close HttpExchange before out.close() on mid-stream abort so ExchangeImpl.close() invokes FixedLengthOutputStream.close() while closed==false, catches the incomplete-stream IOException, and closes the TLS HttpConnection immediately.
            var out=x.getResponseBody();service.store.stream(token,transfer,out);out.close();
            service.store.finishDownload(transfer,true);
        }catch(Exception failure){
            if(transfer!=null)try{service.store.finishDownload(transfer,false);}catch(Exception ignored){System.err.println("MANAGED_EXPORT_DELIVERY_UNKNOWN");}
            if(!sent)throw failure; // After response starts, terminate transfer; never append a success/error body to CSV.
            x.close();
        }finally{downloads.release();}
    }
    private static void tryReply(HttpExchange x,Reply reply){
        if(x.getResponseCode()!=-1)return;
        try{reply(x,reply);}catch(IOException ignored){}
    }
    private static void reply(HttpExchange x,Reply reply)throws IOException {
        var data=new TreeMap<>(reply.data());data.put("outcome",reply.outcome().name());byte[] b=ExportWire.encode(data);
        int status=switch(reply.outcome()){case SUCCESS->200;case DENIED->403;case NOT_FOUND->404;case EXPIRED->410;case BUSY,CAPACITY->429;case UNKNOWN->202;case CONFLICT,STALE_PREVIEW->409;case VALIDATION_ERROR->400;default->503;};
        x.getResponseHeaders().set("Content-Type",ExportWire.MIME);x.sendResponseHeaders(status,b.length);try(var out=x.getResponseBody()){out.write(b);}
    }
    @Override public void close(){server.stop(1);scheduler.shutdownNow();pool.shutdownNow();}
}
