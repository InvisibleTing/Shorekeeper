# Los informes de error que copia el usuario deben poder leerse: no se cambian los nombres.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# Código en C++ que busca clases y campos por su nombre.
-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep class com.github.csukuangfj.** { *; }
-keep class com.google.mlkit.nl.translate.** { *; }
-keep class com.google.android.gms.internal.mlkit_translate.** { *; }

# Puentes entre las páginas web y la app (plugins y navegador).
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }

# PDFBox crea algunas clases por su nombre.
-keep class com.tom_roush.pdfbox.pdmodel.encryption.** { *; }
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**

# Partes opcionales que la app no incluye.
-dontwarn org.tukaani.xz.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.dec.**
-dontwarn org.objectweb.asm.**
-dontwarn org.jspecify.annotations.**
-dontwarn javax.annotation.**
-dontwarn com.google.re2j.**
