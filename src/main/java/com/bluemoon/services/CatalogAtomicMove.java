package com.bluemoon.services;

import com.sun.jna.*;
import com.sun.jna.win32.StdCallLibrary;
import java.io.IOException;
import java.nio.file.*;
import java.util.Locale;

/** Same-volume native rename only; never copy/delete fallback, never REPLACE_EXISTING for a CSV. */
final class CatalogAtomicMove {
    interface Windows extends StdCallLibrary {
        boolean MoveFileExW(WString from,WString to,int flags);
        Pointer CreateFileW(WString path,int access,int share,Pointer security,int disposition,int flags,Pointer template);
        boolean GetFileInformationByHandle(Pointer handle,Pointer info);
        boolean CloseHandle(Pointer handle);
    }
    interface Linux extends Library { int renameat2(int fromDir,String from,int toDir,String to,int flags); }
    private CatalogAtomicMove() { }
    static String windowsFileKey(Path file) throws IOException {
        final Windows api;
        try{api=Native.load("kernel32",Windows.class);}catch(LinkageError unavailable){throw new IOException("File identity unavailable",unavailable);}
        Pointer handle=api.CreateFileW(new WString(file.toString()),0,7,null,3,0x00200000,null);
        if(Pointer.nativeValue(handle)==-1L)throw new IOException("File identity unavailable");
        try(var info=new Memory(52)) {
            if(!api.GetFileInformationByHandle(handle,info))throw new IOException("File identity unavailable");
            return Integer.toUnsignedString(info.getInt(28),16)+":"+Integer.toUnsignedString(info.getInt(44),16)+":"+Integer.toUnsignedString(info.getInt(48),16);
        }finally{api.CloseHandle(handle);}
    }
    static void move(Path from,Path to,boolean replaceJournal) throws IOException {
        if(!Files.getFileStore(from).equals(Files.getFileStore(to.getParent())))throw new AtomicMoveNotSupportedException("stage","target","Different volume");
        String fs=Files.getFileStore(from).type().toLowerCase(Locale.ROOT);
        try {
            if(Platform.isWindows()&&fs.equals("ntfs")) {
                // No COPY_ALLOWED; flag 8 requests write-through. Flag 1 is ONLY for private journal updates.
                boolean ok=Native.load("kernel32",Windows.class).MoveFileExW(new WString(from.toString()),new WString(to.toString()),8|(replaceJournal?1:0));
                if(!ok)throw new IOException("Atomic rename refused (win32 "+Native.getLastError()+")");
            } else if(Platform.isLinux()&&java.util.Set.of("ext4","xfs","btrfs","tmpfs").contains(fs)) {
                if(Native.load("c",Linux.class).renameat2(-100,from.toString(),-100,to.toString(),replaceJournal?0:1)!=0)
                    throw new IOException("Atomic rename refused (errno "+Native.getLastError()+")");
            } else throw new AtomicMoveNotSupportedException("stage","target","Unsupported local filesystem");
        } catch(UnsatisfiedLinkError|NoClassDefFoundError unavailable){throw new IOException("Atomic rename unavailable",unavailable);}
    }
}
