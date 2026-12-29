package com.tahriyne.medback;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.io.File;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Voice input. Two honest modes:
 *  - the system recogniser turns speech into text for the composer (no audio file: Android's
 *    recogniser does not hand the audio back),
 *  - or we record a real audio file, attach it, and the agent works with it inside the Linux.
 * When the device has no Arabic recogniser we say so and offer the recording.
 */
public class Voice {

    public interface Cb {
        void onPartial(String text);

        void onFinal(String text);

        /** canRecord=true means the fallback (record the audio) is the right next step. */
        void onError(String message, boolean canRecord);

        void onRecordingStarted();

        void onRecordingStopped(File file, long millis);
    }

    private SpeechRecognizer recognizer;
    private MediaRecorder recorder;
    private File recordFile;
    private long recordStart;
    private boolean listening;

    public static boolean recognizerAvailable(Context c) {
        try {
            return SpeechRecognizer.isRecognitionAvailable(c);
        } catch (Throwable t) {
            return false;
        }
    }

    public boolean isListening() {
        return listening;
    }

    public boolean isRecording() {
        return recorder != null;
    }

    public void listen(final Activity a, final Cb cb) {
        stopRecording();
        if (!recognizerAvailable(a)) {
            cb.onError("التيليفون ما فيهش محوّل الكلام لنص. نقدر نسجل ليك الصوت ونديرو فالمجلد ديال اللينكس.", true);
            return;
        }
        try {
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(a);
            }
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override
                public void onReadyForSpeech(Bundle params) {
                }

                @Override
                public void onBeginningOfSpeech() {
                }

                @Override
                public void onRmsChanged(float rmsdB) {
                }

                @Override
                public void onBufferReceived(byte[] buffer) {
                }

                @Override
                public void onEndOfSpeech() {
                    listening = false;
                }

                @Override
                public void onError(int error) {
                    listening = false;
                    cb.onError(describe(error), error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED
                            || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
                            || error == SpeechRecognizer.ERROR_NETWORK
                            || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                            || error == SpeechRecognizer.ERROR_SERVER);
                }

                @Override
                public void onResults(Bundle results) {
                    listening = false;
                    ArrayList<String> list = results == null ? null
                            : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (list == null || list.isEmpty() || list.get(0).trim().isEmpty()) {
                        cb.onError("ما سمعتش شي حاجة واضحة. عاود.", true);
                        return;
                    }
                    cb.onFinal(list.get(0).trim());
                }

                @Override
                public void onPartialResults(Bundle partial) {
                    ArrayList<String> list = partial == null ? null
                            : partial.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (list != null && !list.isEmpty()) cb.onPartial(list.get(0));
                }

                @Override
                public void onEvent(int eventType, Bundle params) {
                }
            });

            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, pickLanguage(a));
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, pickLanguage(a));
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, a.getPackageName());
            if (Build.VERSION.SDK_INT >= 23) {
                i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            }
            listening = true;
            recognizer.startListening(i);
        } catch (Throwable t) {
            listening = false;
            cb.onError("ما قدرتش نبدا التسجيل: " + t.getMessage(), true);
        }
    }

    /**
     * Moroccan Arabic where the device has it; Android falls back to plain "ar" when it does not.
     * There is no API to list a recogniser's languages, so the app reports what the recogniser says.
     */
    static String pickLanguage(Context c) {
        return "ar-MA";
    }

    public void stopListening() {
        listening = false;
        try {
            if (recognizer != null) recognizer.stopListening();
        } catch (Throwable ignored) {
        }
    }

    public void destroy() {
        listening = false;
        try {
            if (recognizer != null) recognizer.destroy();
        } catch (Throwable ignored) {
        }
        recognizer = null;
        stopRecording();
    }

    public void startRecording(Context c, File dir) throws Exception {
        stopListening();
        if (!dir.isDirectory()) dir.mkdirs();
        recordFile = new File(dir, "voice-" + System.currentTimeMillis() + ".m4a");
        recorder = new MediaRecorder();
        recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
        recorder.setAudioSamplingRate(16000);
        recorder.setAudioChannels(1);
        recorder.setAudioEncodingBitRate(32000);
        recorder.setOutputFile(recordFile.getAbsolutePath());
        recorder.prepare();
        recorder.start();
        recordStart = System.currentTimeMillis();
    }

    public File stopRecording() {
        if (recorder == null) return null;
        long ms = System.currentTimeMillis() - recordStart;
        try {
            recorder.stop();
        } catch (Throwable ignored) {
        }
        try {
            recorder.release();
        } catch (Throwable ignored) {
        }
        recorder = null;
        File f = recordFile;
        recordFile = null;
        if (f != null && f.exists() && f.length() > 0) {
            lastMillis = ms;
            return f;
        }
        return null;
    }

    private long lastMillis;

    public long lastMillis() {
        return lastMillis;
    }

    static String describe(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_AUDIO:
                return "مشكل فالصوت. جرب مرة أخرى.";
            case SpeechRecognizer.ERROR_CLIENT:
                return "المحوّل تسد. عاود.";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                return "ما عنديش إذن الميكروفون. عطيني الإذن.";
            case SpeechRecognizer.ERROR_NETWORK:
                return "المحوّل ديال النظام كايحتاج الإنترنت وما لقاهش.";
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                return "المحوّل ديال النظام تأخر. عاود.";
            case SpeechRecognizer.ERROR_NO_MATCH:
                return "ما فهمتش. عاود بالشوية.";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                return "المحوّل مشغول. تسنى شوية.";
            case SpeechRecognizer.ERROR_SERVER:
                return "خدمة التحويل ديال النظام ما جاوبتش.";
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                return "ما سمعت حتى حاجة. قرب من الميكرو وعاود.";
            case 12: // ERROR_LANGUAGE_NOT_SUPPORTED
                return "التيليفون ما عندوش محوّل للعربية. نقدر نسجل ليك الصوت.";
            case 13: // ERROR_LANGUAGE_UNAVAILABLE
                return "موديل العربية ما منزّلش فالتيليفون. تقدر تنزلو من إعدادات أندرويد (اللغة والصوت)، ولا نسجل ليك الصوت.";
            default:
                return "التحويل ما نجحش (كود " + error + ").";
        }
    }

    public static String duration(long ms) {
        long s = ms / 1000;
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }
}
