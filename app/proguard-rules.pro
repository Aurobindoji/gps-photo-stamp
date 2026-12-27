# Nothing in this app is looked up by name except what the manifest and the layouts mention, and the
# build keeps those by itself. Names stay readable: the source code is public anyway, and the problem log
# a user sends should mean something at first sight. Only its line numbers are those of the optimized
# code; the mapping file that signRelease puts beside the APK translates them.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable
