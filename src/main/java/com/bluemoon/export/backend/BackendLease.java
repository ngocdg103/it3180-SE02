package com.bluemoon.export.backend;

import java.sql.*;
import java.util.*;

/** Exactly one trusted service process; MySQL owns lifetime and fences every old session on restart. */
public final class BackendLease implements AutoCloseable {
    private final Connection connection;
    public final String epoch=UUID.randomUUID().toString();
    public BackendLease(ExportDatabase.Connections db)throws SQLException {
        connection=db.open();
        try(var q=connection.prepareStatement("SELECT GET_LOCK(CONCAT('bm-export-backend:',DATABASE()),0)")){
            try(var r=q.executeQuery()){if(!r.next()||r.getInt(1)!=1){connection.close();throw new SQLException("Backend already running");}}
        }
        try(var q=connection.prepareStatement("UPDATE backend_epoch SET epoch=? WHERE id=1")){q.setString(1,epoch);if(q.executeUpdate()!=1)throw new SQLException("Provisioning required");}
    }
    public synchronized void check()throws SQLException {try(var q=connection.createStatement();var r=q.executeQuery("SELECT IS_USED_LOCK(CONCAT('bm-export-backend:',DATABASE()))=CONNECTION_ID()")){if(!r.next()||!r.getBoolean(1))throw new SQLException("Backend lease lost");}}
    @Override public synchronized void close()throws SQLException{connection.close();}
}
