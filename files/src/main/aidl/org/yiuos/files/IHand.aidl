package org.yiuos.files;

/** Runs in the process of Shizuku, with the rights of the Android shell. */
interface IHand {
    void destroy() = 16777114;
    /** Rows of "d or f, size, date, name", 500 from the given one. Null when it may not be looked at. */
    String[] list(String path, int from) = 1;
    String look(String path) = 2;
    ParcelFileDescriptor open(String path, boolean write) = 3;
    boolean delete(String path) = 4;
    boolean rename(String from, String to) = 5;
    boolean folder(String path) = 6;
    boolean clearCaches() = 7;
}
