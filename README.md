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


## Rules that never change

**كل أمر كايبان ليك وكايتسنى دوسة «تشغيل». ما كاينش ولا غادي يكون شي إعداد كايخلي الوكيل يشغل أوامر بلا موافقتك.**

The per-command approval card is mandatory in every version. There is no setting, flag, "trusted mode"
or convenience switch that lets the agent run a command without the user's tap - not with the free
keyless provider, and not after the user adds their own API key. Commands come from a model, and on a
free provider the prompt can be shaped by text that lands in the chat, so an auto-run switch would be
a hole built on purpose. If a request for one ever arrives, it goes to the main agent, not into a build.


## What is new in 0.3.0

- **شات بحال التطبيقات الكبار**: فقاعات، وقت، فصل واضح بين نتا وMedBack، Markdown (عناوين، قوائم، اقتباس، جداول)،
  بلوكات كود فيها زر «نسخ»، والجواب كايوصل حرف بحرف (streaming) إلا كان المزود كايدعمو.
- **الصوت**: زر الميكرو كايحوّل الكلام لنص فالتطبيق (محوّل أندرويد) وكايحطو فخانة الكتابة باش تراجعو قبل الإرسال.
  إلا ما كانش محوّل عربي فالتيليفون، التطبيق كايقولها ليك وكايعرض ليك تسجل الصوت؛ التسجيل كايتحط فـ /root/files
  وكايتزاد مع الرسالة. المحوّل ديال أندرويد ما كايرجعش ملف الصوت، حنا ما كانخترعوش نص.
- **الصور والفيديو والملفات**: كلشي كايتنسخ لـ /root/files. التصاوير كاتوصل للموديل كصورة إلا فعّلتي
  «الموديل كايشوف التصاوير»؛ وإلا، ولا إلا رفض، التطبيق كايقول ليك وكايعطي الموديل المسار باش يفحصها بالأوامر.
- **apt كايخدم**: زر «نصّب git/python/ffmpeg» كايحط أمر جاهز، ونتا اللي كاتدوس «تشغيل».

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

## Distribution obligations (if MedBack is ever published or shared)

The bundled Debian rootfs and proot are not ours to relicense. Before any public release or public repo:

- proot is GPLv2: ship the licence text and the corresponding source for the exact binary we ship
  (termux/proot, version in `tools/fetch-proot.sh`), or a written offer to provide it.
- libtalloc is LGPLv3+, libandroid-shmem is MIT: keep their notices with the binaries.
- The Debian rootfs contains hundreds of packages under their own licences: include
  `/usr/share/doc/*/copyright` for what we ship (we prune the docs, so the Debian copyright file and
  the package list must be added back to the distribution), plus a note that we modified the image.
- XZ for Java is public domain.

`THIRD-PARTY.md` lists where each part comes from. Nothing in the build changes for this; it is a
packaging step for the day it is published.
