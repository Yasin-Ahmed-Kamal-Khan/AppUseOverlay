# R8 rules for the release build.
#
# Activities, the service and the boot receiver are kept automatically
# because the manifest names them, and the app doesn't use reflection or
# serialization, so no extra keep rules are needed yet.

# Keep file names and line numbers in crash stack traces (Play Console maps
# the obfuscated names back with the uploaded mapping.txt).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
