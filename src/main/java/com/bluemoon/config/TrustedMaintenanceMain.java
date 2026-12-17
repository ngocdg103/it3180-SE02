package com.bluemoon.config;

import com.bluemoon.auth.ExportScopeBridge;
import com.bluemoon.dao.MySqlTrustedAuthRepository;
import com.bluemoon.export.backend.ExportDatabase;
import com.bluemoon.models.*;
import com.bluemoon.services.*;
import java.nio.file.Path;
import java.nio.file.Files;
import java.time.Clock;
import java.util.*;

/** Launch ONLY on the protected operator host, never the desktop. No DDL or production bypass.
 * Password is read from an interactive console, not arguments/files. Configuration is server-only.
 */
public final class TrustedMaintenanceMain {
    private TrustedMaintenanceMain() { }
    private static DatabaseConnection database(String prefix)throws Exception {
        var env=System.getenv();var url=Objects.requireNonNull(env.get(prefix+"_URL"));
        DatabaseTls.requireVerifiedIdentity(url);
        // All values are supplied explicitly; no desktop account/config inheritance.
        return new DatabaseConnection(DatabaseConfig.load(Path.of("config/operator-unused.properties"),Map.of(
                "BLUEMOON_DB_URL",url,"BLUEMOON_DB_USERNAME",Objects.requireNonNull(env.get(prefix+"_USER")),
                "BLUEMOON_DB_PASSWORD",Objects.requireNonNull(env.get(prefix+"_PASSWORD")))));
    }
    public static void main(String[] args) {
        try {
            if(args.length<2)throw new IllegalArgumentException();
            var console=System.console();if(console==null)throw new IllegalStateException("Operator console required");
            DatabaseTls.requireVerifiedIdentity(System.getenv("ME_CORE_URL"));
            var core=new TrustedAuthBackendService(new MySqlTrustedAuthRepository(ExportDatabase.environment("ME_CORE")::open),
                    ExportScopeBridge.NO_OP,UUID.randomUUID().toString());
            var operator=new TrustedMaintenanceOperator(core,database("BM_OPERATOR_SOURCE"),database("BM_OPERATOR_TARGET"),
                    database("BM_OPERATOR_RESIDENCE"),BackupPolicy.load(),Clock.systemUTC());
            String username=console.readLine("Operator account: ");char[] password=console.readPassword("Password: ");
            TrustedAuthBackendService.LoginResult login;
            try {login=core.login(username,new String(password));}finally{Arrays.fill(password,'\0');}
            if(!login.authResult().isSuccess())throw new AccessDeniedException("Operator login denied");
            String token=login.bearerToken();
            try {
                switch(args[0]) {
                    case "backup" -> {if(args.length!=2)throw new IllegalArgumentException();operator.backup(token,Path.of(args[1]));}
                    case "restore" -> {if(args.length!=2)throw new IllegalArgumentException();operator.restore(token,Path.of(args[1]));}
                    case "residence-history" -> {if(args.length!=2)throw new IllegalArgumentException();if(!operator.residence(token).history(Long.parseLong(args[1])).isSuccess())throw new IllegalStateException();}
                    case "residence-record" -> {
                        if(args.length!=4)throw new IllegalArgumentException();
                        var result=operator.residence(token).record(new ResidenceChangeForm(Long.parseLong(args[1]),
                                ResidenceEventType.valueOf(args[2]),args[3],null,null,null,null,null));
                        if(!result.isSuccess())throw new IllegalStateException();
                    }
                    case "residence-register" -> {
                        if(args.length!=2)throw new IllegalArgumentException();var path=Path.of(args[1]);
                        if(Files.size(path)>8192)throw new IllegalArgumentException();var form=new Properties();
                        try(var input=Files.newBufferedReader(path)){form.load(input);}
                        if(!form.stringPropertyNames().equals(Set.of("request","household","name","birth","gender","cccd","relation","date","event")))throw new IllegalArgumentException();
                        var resident=new ResidentForm(form.getProperty("household"),form.getProperty("name"),form.getProperty("birth"),
                                Gender.valueOf(form.getProperty("gender")),form.getProperty("cccd"),RelationToHead.valueOf(form.getProperty("relation")),form.getProperty("date"));
                        if(!operator.residence(token).register(new ResidenceNewResidentForm(form.getProperty("request"),resident,
                                ResidenceEventType.valueOf(form.getProperty("event")),form.getProperty("date"),null)).isSuccess())throw new IllegalStateException();
                    }
                    case "residence-correct" -> {
                        if(args.length!=6)throw new IllegalArgumentException();var service=operator.residence(token);
                        var form=new ResidenceCorrectionForm(Long.parseLong(args[1]),ResidenceEventType.valueOf(args[2]),args[3],args[4],args[5],null,null);
                        var preview=service.previewCorrection(form);if(!preview.isSuccess())throw new IllegalStateException();
                        var confirmations=new HashMap<String,ResidenceHeadConfirmation>();
                        for(var household:preview.data().orElseThrow().households()) {
                            console.printf("Household %s; before=%s; after=%s%n",household.household(),household.beforeMembers(),household.afterMembers());
                            Long head=household.retainedHead();
                            if(head==null&&!household.afterMembers().isEmpty()) {
                                console.printf("Eligible heads: %s%n",household.eligibleReplacementHeads());
                                head=Long.valueOf(console.readLine("Select head ID: "));
                            }
                            if(!"CONFIRM".equals(console.readLine("Type CONFIRM for this before/after: ")))throw new IllegalStateException();
                            confirmations.put(household.household(),new ResidenceHeadConfirmation(household.beforeMembers(),head,true));
                        }
                        if(!service.correct(new ResidenceCorrectionForm(form.correctsEventId(),form.correctedEventType(),form.effectiveDate(),
                                form.sourceHousehold(),form.targetHousehold(),null,null,confirmations)).isSuccess())throw new IllegalStateException();
                    }
                    default -> throw new IllegalArgumentException();
                }
                console.printf("OPERATOR_SUCCESS%n");
            } finally {core.logout(token);}
        } catch(Exception failure) {System.err.println("OPERATOR_DENIED_OR_FAILED; no success claim");System.exit(1);}
    }
}
