# ZapTV: R8 solo para quitar código no usado (Media3 trae mucho). Sin ofuscar (logs y trazas legibles) y conservando
# todo el paquete de la app tal cual. Media3 aporta sus propias reglas (consumer-rules).
-dontobfuscate
-keep class es.davidparamo.zaptv.** { *; }
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

-keep class org.lsposed.hiddenapibypass.** { *; }

# 0.9.1: stubs AIDL del OrangeCheckService del KAON
-keep class com.kaon.orangecheckservice.** { *; }
