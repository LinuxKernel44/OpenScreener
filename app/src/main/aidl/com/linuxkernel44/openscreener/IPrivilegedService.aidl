package com.linuxkernel44.openscreener;

interface IPrivilegedService {
    int uid() = 1;
    /** Returns the exit code on the first line, then the merged output. */
    String run(String command, int timeoutSeconds) = 2;
    /** Starts a long-running command and returns its stdout. It dies with [owner]. */
    ParcelFileDescriptor open(String command, IBinder owner) = 3;
    void stop(IBinder owner) = 4;
    /** Reserved by Shizuku to destroy the user service. */
    void destroy() = 16777114;
}
