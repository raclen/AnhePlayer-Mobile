# JNI 方法名和 WmaCancelSignal.shouldCancel 由 C 侧按符号/名称查找，不能被裁剪。
-keepclasseswithmembernames,includedescriptorclasses class com.dd3boh.wma.WmaNative { native <methods>; }
-keep interface com.dd3boh.wma.WmaCancelSignal { *; }
