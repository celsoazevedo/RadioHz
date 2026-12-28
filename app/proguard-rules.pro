# The debug log says what failed by its exception's class, which must read the same in a shrunk
# build: the app's, Media3's and OkHttp's exceptions keep their names (docs/release.md, Build types).
-keepnames class * extends java.lang.Throwable
