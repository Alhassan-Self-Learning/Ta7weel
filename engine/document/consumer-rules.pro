# PdfBox's support for certificates is there without the library it needs. See build.gradle.kts.
-dontwarn org.bouncycastle.**
# Only used to look at JPEG 2000 pictures. Ta7weel copies them as they are, and Android draws the pages.
-dontwarn com.gemalto.jp2.**
# Uses constructors that only Android itself and classes in its package can see.
-keep class android.print.PrintResults { *; }
-keep class android.print.PrintResults$* { *; }
