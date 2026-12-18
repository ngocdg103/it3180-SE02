package com.bluemoon.export.backend;

import java.sql.*;
import java.util.*;

/** Backend-only secret-bearing configuration. Never serializable or printable as a record. */
public final class ExportDatabase {
    private final String url,user,password;
    public ExportDatabase(String url,String user,String password){this.url=Objects.requireNonNull(url);this.user=Objects.requireNonNull(user);this.password=Objects.requireNonNull(password);if(!url.startsWith("jdbc:mysql:")||user.isBlank()||password.isBlank())throw new IllegalArgumentException("Backend database configuration");}
    public static ExportDatabase environment(String prefix){var e=System.getenv();String url=e.get(prefix+"_URL");if(!"1".equals(e.get("ME_MYSQL_TEST"))&&(url==null||!url.contains("sslMode=VERIFY_IDENTITY")))throw new IllegalArgumentException("Verified database TLS required");return new ExportDatabase(url,e.get(prefix+"_USER"),e.get(prefix+"_PASSWORD"));}
    public Connection open()throws SQLException {var p=new Properties();p.setProperty("user",user);p.setProperty("password",password);p.setProperty("connectTimeout","5000");p.setProperty("socketTimeout","10000");return DriverManager.getConnection(url,p);}
    @Override public String toString(){return "ExportDatabase[redacted]";}
    @FunctionalInterface public interface Connections{Connection open()throws SQLException;}
}
