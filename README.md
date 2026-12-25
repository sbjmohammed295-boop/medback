# MedBack

وكيل ذكاء اصطناعي على تيليفون أندرويد، وفيه لينكس ديالو مدموج فيه. ما كايتطلبش Termux ولا أي تطبيق آخر.

An Android AI agent with its own Linux inside the app. No Termux, no second app, no permission in Settings.

## What is inside (0.2.0)

- شات مع أي مزود متوافق مع OpenAI: رابط + مفتاح + اسم موديل. وموديل مجاني بلا مفتاح من البداية.
- لينكس مدموج: Debian arm64 كايدور بـ proot، كايتفك من داخل الـAPK أول مرة كاتحل التطبيق.
- الموديل كايقترح أوامر فبلوك `run`. كل أمر كايبان فكارت: تشغيل / تعديل / رفض. ما كايتنفذش بلا موافقتك.
- طرفية داخل التطبيق: bash حقيقي على نفس اللينكس، والجلسة كاتبقى (cd والإعدادات كايبقاو).
- `/sdcard` داخل اللينكس: مجلد خاص بالتطبيق بلا أي إذن، ولا التخزين الحقيقي إلا عطيتي الصلاحية.
- المفتاح كايتخزن مشفّر فـ Android Keystore.

## Build

بلا Gradle. aapt2 + javac + d8 + zipalign + apksigner.

```
tools/fetch-rootfs.sh     # app/assets/rootfs.tar.xz  (Debian arm64, pruned, xz)
tools/fetch-proot.sh      # prebuilt/arm64-v8a/*.so   (proot from Termux packages)
SDK=/path/android-sdk JAVA_HOME=/path/jdk17 ./build.sh
```

المطلوب: build-tools 34، platform 32 (android.jar)، JDK 17، و xz على الجهاز.

## Layout

```
app/AndroidManifest.xml
app/assets/rootfs.tar.xz          لينكس مضغوط (كايتولد بالسكريبت، ماشي فالجيت)
app/res/…                         الموارد والأيقونة
app/src/com/tahriyne/medback/
    MainActivity.java             الواجهة: شات، طرفية، إعدادات، شاشة التفكيك
    Env.java                      تفكيك اللينكس + تشغيل proot + جلسة bash
    TarExtractor.java             قاري tar (ملفات، دلائل، symlinks، hardlinks، pax)
    CountingInputStream.java      تقدم التفكيك
    Fs.java / AndroidFs.java      symlink/link/chmod عبر android.system.Os
    Protocol.java                 الرسائل واستخراج أوامر ```run
    Llm.java                      عميل OpenAI-compatible
    Prefs.java                    الإعدادات + تشفير المفتاح
prebuilt/arm64-v8a/               proot + libtalloc + libandroid-shmem
libs/xz-1.9.jar                   XZ (public domain)
build.sh
```

## Known limits

- proot ماشي روت حقيقي: ما كاينش systemd ولا خدمات نظامية، ولا kernel modules، ولا أجهزة.
- الطرفية سطرية: vim/top وبرامج الشاشة الكاملة ما كايتصرفوش مزيان.
- أمر واحد فكل مرة، وبلا streaming من الموديل.
- إلا تقتل التطبيق والامر كايدور، الجلسة كاتسالي.
- لينكس arm64 فقط.
EOF
