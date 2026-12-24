package com.volna.labcare.config;

public class ConflictException extends RuntimeException {
    private final Integer currentRevision;

    public ConflictException(String message) {
        this(message, null);
    }

    public ConflictException(String message, Integer currentRevision) {
        super(message);
        this.currentRevision = currentRevision;
    }

    public Integer getCurrentRevision() {
        return currentRevision;
    }
}