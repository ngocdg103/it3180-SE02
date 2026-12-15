package com.bluemoon.services;

import com.bluemoon.models.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.*;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.security.*;
import java.util.*;

/** Private per-request journal. Paths/identity/hash here are NOT audit payloads. No CSV/recipient/purpose. */
final class CatalogExportJournal implements AutoCloseable {
    enum State { INTENT, STAGING, READY, PUBLISHING, PUBLISHED, COMPLETE, FAILED, UNKNOWN }
    record Entry(UUID id,Account actor,long session,int count,Path target,Path directory,String digest,String fileKey,State state) {
        Entry state(State next){return new Entry(id,actor,session,count,target,directory,digest,fileKey,next);}
        Entry identity(String key){return new Entry(id,actor,session,count,target,directory,digest,key,state);}
        Path stage(){return directory.resolve("payload.part");}
    }
    private final Path root;
    private final FileChannel channel;
    private final FileLock lock;
    CatalogExportJournal(Path configuredRoot) throws IOException {
        root=configuredRoot.toAbsolutePath().normalize();
        if(!Files.exists(root,LinkOption.NOFOLLOW_LINKS))privateDirectory(root);
        requirePrivate(root);
        channel=FileChannel.open(root.resolve("requests.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);
        FileLock acquired;
        try{acquired=channel.tryLock();}catch(OverlappingFileLockException busy){channel.close();throw new IOException("Journal in use");}
        if(acquired==null){channel.close();throw new IOException("Journal in use");}lock=acquired;
    }
    static void privateDirectory(Path path) throws IOException {
        // Fail closed if the filesystem cannot install owner-only access before any payload is written.
        if(Files.getFileStore(path.getParent()).supportsFileAttributeView("posix"))
            Files.createDirectory(path,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        else {
            var owner=path.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName(System.getProperty("user.name"));
            var acl=AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(owner)
                .setPermissions(EnumSet.allOf(AclEntryPermission.class)).setFlags(AclEntryFlag.FILE_INHERIT,AclEntryFlag.DIRECTORY_INHERIT).build();
            FileAttribute<List<AclEntry>> attribute=new FileAttribute<>(){public String name(){return "acl:acl";}public List<AclEntry> value(){return List.of(acl);}};
            Files.createDirectory(path,attribute);
        }
        requirePrivate(path);
    }
    static void requirePrivate(Path path) throws IOException {
        if(Files.isSymbolicLink(path)||!Files.isDirectory(path,LinkOption.NOFOLLOW_LINKS))throw new IOException("Private directory required");
        var posix=Files.getFileAttributeView(path,PosixFileAttributeView.class,LinkOption.NOFOLLOW_LINKS);
        if(posix!=null){if(!Files.getPosixFilePermissions(path).equals(PosixFilePermissions.fromString("rwx------")))throw new IOException("Private permissions required");}
        else {
            var acl=Files.getFileAttributeView(path,AclFileAttributeView.class,LinkOption.NOFOLLOW_LINKS);
            if(acl==null)throw new IOException("Private ACL unavailable");
            var owner=Files.getOwner(path);
            for(var entry:acl.getAcl())if(entry.type()==AclEntryType.ALLOW&&!entry.principal().equals(owner))throw new IOException("Private ACL required");
        }
    }
    void save(Entry e) throws IOException {
        var p=new Properties();p.setProperty("id",e.id().toString());p.setProperty("actor",Long.toString(e.actor().userId()));p.setProperty("username",e.actor().username());
        p.setProperty("role",e.actor().role().name());p.setProperty("session",Long.toString(e.session()));p.setProperty("count",Integer.toString(e.count()));
        p.setProperty("target",e.target().toString());p.setProperty("directory",e.directory().toString());p.setProperty("digest",e.digest());p.setProperty("key",e.fileKey());p.setProperty("state",e.state().name());
        var bytes=new ByteArrayOutputStream();p.store(bytes,null);
        Path tmp=root.resolve(e.id()+"-"+UUID.randomUUID()+".tmp"),dest=root.resolve(e.id()+".request");
        try{writeNew(tmp,bytes.toByteArray());CatalogAtomicMove.move(tmp,dest,true);forceDirectory(root);}
        finally{Files.deleteIfExists(tmp);}
    }
    List<Entry> entries() throws IOException {
        var result=new ArrayList<Entry>();try(var paths=Files.newDirectoryStream(root,"*.request")){
            for(var path:paths){var p=new Properties();try(var in=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)){p.load(in);}
                try{
                    var id=UUID.fromString(p.getProperty("id"));if(!path.getFileName().toString().equals(id+".request"))throw new IllegalArgumentException();
                    var target=Path.of(p.getProperty("target"));var directory=Path.of(p.getProperty("directory"));
                    if(!target.isAbsolute()||!directory.equals(target.getParent().resolve(".bluemoon-catalog-"+id)))throw new IllegalArgumentException();
                    var actor=new Account(Long.parseLong(p.getProperty("actor")),p.getProperty("username"),"",Role.valueOf(p.getProperty("role")));
                    long session=Long.parseLong(p.getProperty("session"));int count=Integer.parseInt(p.getProperty("count"));
                    String digest=p.getProperty("digest"),key=p.getProperty("key");
                    if(session<=0||count<=0||actor.userId()<=0||actor.role()==Role.RESIDENT||!digest.matches("[0-9a-f]{64}")||key==null)throw new IllegalArgumentException();
                    result.add(new Entry(id,actor,session,count,target,directory,digest,key,State.valueOf(p.getProperty("state"))));
                }catch(RuntimeException corrupt){throw new IOException("Invalid request journal",corrupt);}
            }
        }return List.copyOf(result);
    }
    static void writeNew(Path path,byte[] data) throws IOException {
        try(var file=FileChannel.open(path,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)){
            var buffer=ByteBuffer.wrap(data);while(buffer.hasRemaining())file.write(buffer);file.force(true);
        }
    }
    static void forceDirectory(Path directory) throws IOException {
        // Windows native rename uses WRITE_THROUGH; directory fsync is supported on POSIX only.
        if(Files.getFileStore(directory).supportsFileAttributeView("posix"))try(var c=FileChannel.open(directory,StandardOpenOption.READ)){c.force(true);}
    }
    static String key(Path file) throws IOException {
        var attr=Files.readAttributes(file,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        if(!attr.isRegularFile())throw new IOException("File identity unavailable");
        if(com.sun.jna.Platform.isWindows())return CatalogAtomicMove.windowsFileKey(file);
        if(attr.fileKey()==null)throw new IOException("File identity unavailable");return attr.fileKey().toString();
    }
    static String hash(byte[] bytes) {try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}}
    static boolean matches(Entry e,Path file) throws IOException {
        return Files.exists(file,LinkOption.NOFOLLOW_LINKS)&&key(file).equals(e.fileKey())&&hash(Files.readAllBytes(file)).equals(e.digest());
    }
    static void cleanStage(Entry e) throws IOException {
        if(Files.exists(e.directory(),LinkOption.NOFOLLOW_LINKS)){
            requirePrivate(e.directory());
            Path owner=e.directory().resolve("request.owner");
            if(!Files.readString(owner).equals(e.id().toString()))throw new IOException("Stage owner missing");
            if(Files.exists(e.stage(),LinkOption.NOFOLLOW_LINKS)){
                if(!Files.isRegularFile(e.stage(),LinkOption.NOFOLLOW_LINKS))throw new IOException("Unknown stage entry");
                if(!e.fileKey().isEmpty()&&!key(e.stage()).equals(e.fileKey()))throw new IOException("Stage ownership mismatch");
                Files.delete(e.stage());
            }
            Files.delete(owner);
            Files.delete(e.directory()); // Nonrecursive; never delete an unknown child or final target.
        }
    }
    @Override public void close() throws IOException {try{lock.release();}finally{channel.close();}}
}
