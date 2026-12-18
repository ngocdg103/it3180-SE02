package com.bluemoon.config;

import com.bluemoon.auth.TrustedAuthHttpClient;
import com.bluemoon.services.RemoteAuthenticationService;
import com.bluemoon.services.RemotePersonalAccountService;
import java.net.URI;
import javax.net.ssl.SSLContext;

/** Shared HTTPS client and generation-fenced Auth/account adapters. No server credentials or JDBC fallback. */
public record DesktopAuthComposition(RemoteAuthenticationService authentication,
                                     RemotePersonalAccountService personalAccount) {
    public static DesktopAuthComposition create(URI endpoint, SSLContext ssl) {
        var transport = new TrustedAuthHttpClient(endpoint, ssl);
        var authentication = new RemoteAuthenticationService(transport);
        return new DesktopAuthComposition(authentication, new RemotePersonalAccountService(transport, authentication));
    }
}
