# Room and ML Kit ship consumer rules. R8 still broke ML Kit text recognition at runtime (a null in
# TextRecognition.getClient), so the ML Kit and Play services internals are kept whole.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-keep class com.google.android.gms.common.internal.** { *; }
-keep class com.google.firebase.components.** { *; }
-dontwarn com.google.mlkit.**
# GenAI (Gemini Nano via AICore) and image labeling are covered by com.google.mlkit.** above; the proto classes
# the GenAI runtime reads by reflection are kept too.
-keep class com.google.android.gms.internal.mlkit_genai_** { *; }
-keep class com.google.mlkit.genai.** { *; }
-dontwarn com.google.android.gms.internal.mlkit_genai_**
