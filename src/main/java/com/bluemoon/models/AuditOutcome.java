package com.bluemoon.models;

/** SUCCESS for committed DB writes; STARTED/FAILED only for backup/restore intent and result rows. */
public enum AuditOutcome { SUCCESS, STARTED, FAILED }
