# R8 rules for the release build (minified and resource-shrunk).
#
# Audited (6.4): every library the app uses ships its own consumer rules, applied automatically:
# Room, kotlinx.serialization (generated $$serializer classes), OkHttp, Firebase Auth/Messaging,
# Credential Manager + Play services auth, googleid, Hilt/Dagger, WorkManager, Glance, DataStore,
# Coil, Jsoup and Navigation. The app has no reflection of its own (no Gson/Moshi/Retrofit) and
# the Tier 2 WebView only uses evaluateJavascript (no @JavascriptInterface), so it needs no
# rules of its own beyond those below. R8 reports no missing classes.
# Check after a dependency upgrade: app/build/outputs/mapping/release/configuration.txt.

# Readable crash stack traces: line numbers stay, file names become "SourceFile". Play Console
# deobfuscates them with the mapping.txt uploaded alongside the bundle.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Credential Manager loads its Play services provider by reflection. credentials-play-services-auth
# 1.6+ ships a narrower rule for it; this one stays as a safety net (documented keep rule).
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** {
  *;
}
