# MedBack

وكيل ذكاء اصطناعي على تيليفون أندرويد، كايشغّل أوامر حقيقية في Termux بموافقتك.

An Android AI agent that runs real commands in Termux, with your approval before every command.

## What it does (0.1.0)

- شات مع الموديل: أي مزود متوافق مع OpenAI (رابط + مفتاح + اسم الموديل).
- موديل مجاني بلا مفتاح من البداية (Pollinations). الحد: جواب واحد كل 45 ثانية.
- الموديل كايقترح أوامر فبلوك `run`. كل أمر كايبان ليك فكارت، وتقدر تشغّلو، تعدّلو، ولا ترفضو.
- الأوامر كايتنفذو فـ Termux عبر RUN_COMMAND intent: bash حقيقي، python، git، ffmpeg، pkg.
- الطرفية: تاب فيه طرفية يدوية على نفس Termux.
- النتيجة (stdout / stderr / exit code) كاترجع للشات وكايتكمل بها الوكيل.
- المفتاح كايتخزن مشفّر فـ Android Keystore.

## Install

1. نصّب Termux من F-Droid: <https://f-droid.org/packages/com.termux/>
2. فـ Termux:
   ```
   echo "allow-external-apps=true" >> ~/.termux/termux.properties
   termux-reload-settings
   ```
3. فعّل الإذن: الإعدادات → التطبيقات → MedBack → الصلاحيات → صلاحيات إضافية → شغّل الأوامر في Termux
4. حل MedBack → الإعدادات → فحص → خاصو يقول "Termux واجد والإذن معطى".

## Build

بلا Gradle. aapt2 + javac + d8 + zipalign + apksigner.

```
SDK=/path/to/android-sdk JAVA_HOME=/path/to/jdk17 ./build.sh
```

المطلوب: build-tools 34، platform 32 (android.jar)، JDK 17.

## Layout

```
app/AndroidManifest.xml
app/res/…                    resources + icons
app/src/com/tahriyne/medback/
    MainActivity.java        الواجهة كاملة: شات، طرفية، إعدادات
    Protocol.java            صياغة الرسائل واستخراج أوامر ```run
    Llm.java                 عميل OpenAI-compatible (HttpURLConnection)
    Termux.java              RUN_COMMAND intent
    CmdResultReceiver.java   استقبال stdout/stderr/exit
    Prefs.java               الإعدادات + تشفير المفتاح
build.sh
```

## Known limits

- ما كاينش streaming: الجواب كايوصل مرة وحدة.
- ما كاينش تنفيذ متوازي: أمر واحد فكل مرة.
- إلا تقتل العملية ديال التطبيق والامر باقي كايدور، النتيجة كاتضيع.
- ما كاينش ملفات مشاريع ولا ذاكرة طويلة. النسخة 0.1.0 هي الأساس.

## Package

`com.tahriyne.medback` — ما تبدلوش، باش التحديثات يتنصبو فوق القديم.
