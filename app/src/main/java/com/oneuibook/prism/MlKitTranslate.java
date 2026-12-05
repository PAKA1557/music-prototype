package com.oneuibook.prism;

import android.content.Context;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.common.model.RemoteModelManager;
import com.google.mlkit.common.sdkinternal.MlKitContext;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.TranslateRemoteModel;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Lyrics translation with Google ML Kit (mod): runs on the phone with no key and no translation service of the
 * phone's own. Each language needs its model (about 30 MB) once, downloaded by ML Kit from Google; after that the
 * lyrics text never leaves the phone. Pairs without English go through English inside ML Kit.
 */
final class MlKitTranslate {
    private MlKitTranslate() {}

    /** Download models over Wi-Fi only (default on). */
    static final String PREF_WIFI_ONLY = "mt_mlkit_wifi_only";

    private static void init(Context c) {
        MlKitContext.initializeIfNeeded(c.getApplicationContext());
    }

    static boolean wifiOnly(Context c) { return MainActivity.prefs(c).getBoolean(PREF_WIFI_ONLY, true); }

    /** On Wi-Fi (or another unmetered network) right now? */
    static boolean onWifi(Context c) {
        try {
            android.net.ConnectivityManager cm = c.getSystemService(android.net.ConnectivityManager.class);
            android.net.NetworkCapabilities nc = cm == null ? null : cm.getNetworkCapabilities(cm.getActiveNetwork());
            return nc != null && (nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)
                    || nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED));
        } catch (Throwable t) { return false; }
    }

    private static boolean downloaded(String lang) throws Exception {
        return Tasks.await(RemoteModelManager.getInstance().isModelDownloaded(new TranslateRemoteModel.Builder(lang).build()), 10, TimeUnit.SECONDS);
    }

    /** Translates src (source language guessed from its script) into target; null if it can't. Worker thread. */
    static List<String> translate(Context c, List<String> src, String target) throws Exception {
        String s = TranslateLanguage.fromLanguageTag(LyricsTranslate.guessLang(src));
        String t = TranslateLanguage.fromLanguageTag(target);
        if (s == null || t == null || s.equals(t)) return null;
        init(c);
        Translator tr = Translation.getClient(new TranslatorOptions.Builder().setSourceLanguage(s).setTargetLanguage(t).build());
        try {
            DownloadConditions.Builder dc = new DownloadConditions.Builder();
            if (wifiOnly(c)) {
                // a model still to download and no Wi-Fi: say so now instead of waiting for Wi-Fi
                if (!onWifi(c) && !(downloaded(s) && downloaded(t))) return null;
                dc.requireWifi();
            }
            // first use of a language: the model download (it keeps going in the background if this times out)
            Tasks.await(tr.downloadModelIfNeeded(dc.build()), 90, TimeUnit.SECONDS);
            List<String> out = new ArrayList<>(src.size());
            for (String line : src) out.add(Tasks.await(tr.translate(line), 20, TimeUnit.SECONDS));
            return out;
        } finally {
            tr.close();
        }
    }

    /** Languages whose model is on the phone (English is built in), e.g. ["en", "ja", "ko"]; on the main thread. */
    static void downloaded(Context c, Consumer<List<String>> done) {
        try {
            init(c);
            RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel.class)
                    .addOnSuccessListener(set -> {
                        List<String> l = new ArrayList<>();
                        for (TranslateRemoteModel m : set) l.add(m.getLanguage());
                        Collections.sort(l);
                        done.accept(l);
                    })
                    .addOnFailureListener(e -> done.accept(Collections.emptyList()));
        } catch (Throwable t) { done.accept(Collections.emptyList()); }
    }

    /** Deletes every downloaded model except English (built in); done runs on the main thread. */
    static void deleteAll(Context c, Runnable done) {
        try {
            init(c);
            RemoteModelManager mm = RemoteModelManager.getInstance();
            mm.getDownloadedModels(TranslateRemoteModel.class).addOnCompleteListener(task -> {
                Set<TranslateRemoteModel> set = task.isSuccessful() ? task.getResult() : null;
                List<com.google.android.gms.tasks.Task<Void>> dels = new ArrayList<>();
                if (set != null) for (TranslateRemoteModel m : set)
                    if (!TranslateLanguage.ENGLISH.equals(m.getLanguage())) dels.add(mm.deleteDownloadedModel(m));
                Tasks.whenAllComplete(dels).addOnCompleteListener(x -> done.run());
            });
        } catch (Throwable t) { done.run(); }
    }

    /** "한국어, 日本語" — model languages in the app's language. */
    static String names(Context c, List<String> langs) {
        Locale ui = c.getResources().getConfiguration().getLocales().get(0);
        StringBuilder sb = new StringBuilder();
        for (String l : langs) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(new Locale(l).getDisplayLanguage(ui));
        }
        return sb.toString();
    }
}
