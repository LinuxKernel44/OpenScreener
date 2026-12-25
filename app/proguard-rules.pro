# Shizuku instantiates the user service by class name in its own process.
-keep class com.linuxkernel44.openscreener.priv.PrivilegedUserService { *; }
-keep class com.linuxkernel44.openscreener.IPrivilegedService { *; }
-keep class com.linuxkernel44.openscreener.IPrivilegedService$* { *; }
