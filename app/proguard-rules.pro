# Enum names are also stored in preferences and operation metadata.
-keepclassmembers enum com.purefiles.explorer.** {
    public static final ** *;
}
