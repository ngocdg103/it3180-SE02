package com.bluemoon.services;

import com.bluemoon.export.client.ExportClient;
import com.bluemoon.export.ExportContract.*;
import com.bluemoon.models.Account;
import java.util.*;

/** Optional server-auth adapter. Publishes only identity returned by trusted HTTPS login; not navigation wiring. */
public final class ManagedAuthenticationService implements AuthenticationService {
    private final ExportClient client;
    public ManagedAuthenticationService(ExportClient client){this.client=Objects.requireNonNull(client);}
    public AuthResult login(String username,String password){
        synchronized(AuthService.AUTH_LOCK){
            SessionContext.clear();
            try{var account=client.login(username,password);SessionContext.setCurrentUser(account);client.bindToDesktopSession();return AuthResult.success(account);}
            catch(Exception failure){SessionContext.clear();try{client.logout();}catch(Exception ignored){}return AuthResult.failure(failure instanceof Rejected r&&r.outcome==Outcome.VALIDATION_ERROR?AuthStatus.VALIDATION_ERROR:failure instanceof Rejected?AuthStatus.INVALID_CREDENTIALS:AuthStatus.SYSTEM_ERROR,"Không đăng nhập được backend.");}
        }
    }
    public void logout(){synchronized(AuthService.AUTH_LOCK){SessionContext.clear();try{client.logout();}catch(Exception ignored){}}}
    public Optional<Account> currentUser(){return SessionContext.getCurrentUser();}
}
