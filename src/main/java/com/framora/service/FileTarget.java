package com.framora.service;

/**
 * A stored file that a controller should send to the caller.
 *
 * @param key         storage key
 * @param filename    name shown to the user when downloading
 * @param contentType MIME type
 */
public record FileTarget(String key, String filename, String contentType) {}
