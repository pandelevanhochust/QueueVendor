package com.favorifoto.queue.storage;

/** Where Theme preview images live. The database stores only the object key. */
public interface ThemeImageStorage {
    void put(String key, byte[] data, String contentType);

    void delete(String key);

    /** URL a browser can load the image from. */
    String publicUrl(String key);
}
