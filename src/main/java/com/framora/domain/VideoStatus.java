package com.framora.domain;

public enum VideoStatus {
    /** Uploaded, preview copy is being created by FFmpeg. */
    PROCESSING,
    /** Preview is ready, the client can review it. */
    READY,
    /** Preview could not be created. */
    FAILED
}
