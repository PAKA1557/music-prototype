package com.oneuibook.prism;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Whole-song, context-aware LLM lyrics translation with permanent local SQLite caching.
 *
 * <ul>
 *   <li>Primary:  DeepSeek V4.1-Flash-1214 ({@value #MODEL_DEEPSEEK}, {@code reasoning_effort=low}) when DeepSeek key is set</li>
 *   <li>Fallback: Groq free tier — {@value #MODEL_GROQ_PRIMARY} (Qwen 3.8 27B) → {@value #MODEL_GROQ_FALLBACK} (GPT-OSS 120B)</li>
 *   <li>Streaming SSE ({@code stream: true}, {@code include_usage: true}) for true TTFB / generation / token metrics.</li>
 *   <li>Storage: permanent SQLite DB ({@link LyricsTranslateDb}); each song is translated once and reused offline.</li>
 *   <li>API keys: stored encrypted in {@link SecureVault}.</li>
 * </ul>
 */
final class LyricsTranslate {
    private LyricsTranslate() {}

    static final String KEY_DEEPSEEK = "mt_deepseek_key";
    static final String KEY_GROQ = "mt_groq_key";
    static final String PREF_KEY_CLEARED = "mt_groq_key_cleared";

    static final String DEEPSEEK_ENDPOINT = "https://api.deepseek.com/chat/completions";
    static final String DEEPSEEK_KEYS_URL = "https://platform.deepseek.com/api_keys";
    static final String GROQ_ENDPOINT = "https://api.groq.com/openai/v1/chat/completions";
    static final String GROQ_KEYS_URL = "https://console.groq.com/keys";

    static final String MODEL_DEEPSEEK = "deepseek-flash";
    static final String MODEL_GROQ_PRIMARY = "qwen/qwen3.8-27b";
    static final String MODEL_GROQ_FALLBACK = "openai/gpt-oss-120b";
    // Aliases kept for tests
    static final String MODEL_PRIMARY = MODEL_GROQ_PRIMARY;
    static final String MODEL_FALLBACK = MODEL_GROQ_FALLBACK;

    static final String LABEL_DEEPSEEK = "DeepSeek V4.1-Flash";
    static final String LABEL_GROQ_PRIMARY = "Groq Qwen 3.8 27B";
    static final String LABEL_GROQ_FALLBACK = "Groq GPT-OSS 120B";
    static final String LABEL_PRIMARY = LABEL_GROQ_PRIMARY;
    static final String LABEL_FALLBACK = LABEL_GROQ_FALLBACK;

    /** DeepSeek only: thinking mode disabled. */
    static final String EFFORT_NONE = "none";

    enum Provider { DEEPSEEK, GROQ }
    enum Error { NONE, NO_KEY, INVALID_KEY, RATE_LIMITED, NETWORK, FAILED }

    static final class Outcome {
        final boolean ok;
        final Error error;
        final String trace;
        Outcome(boolean ok, Error error) { this(ok, error, ""); }
        Outcome(boolean ok, Error error, String trace) {
            this.ok = ok;
            this.error = error;
            this.trace = trace == null ? "" : trace;
        }
    }

    private static volatile Error lastError = Error.NONE;
    private static volatile String lastTrace = "";

    /** Hook for deterministic unit tests (intercepts HTTP POST to DeepSeek / Groq). */
    interface Transport {
        HttpReply post(String url, String apiKey, String requestJson) throws Exception;
    }

    static final class HttpReply {
        final int code;
        final String body;
        final long ttfbMs;
        final long genMs;
        HttpReply(int code, String body) { this(code, body, 0L, 0L); }
        HttpReply(int code, String body, long ttfbMs, long genMs) {
            this.code = code;
            this.body = body == null ? "" : body;
            this.ttfbMs = ttfbMs;
            this.genMs = genMs;
        }
    }

    static volatile Transport testTransport;

    private static final Pattern THINK_BLOCK = Pattern.compile("(?is)<think>.*?</think>");
    private static final Pattern CODE_FENCE_OPEN = Pattern.compile("^\\s*```(?:json)?\\s*\\r?\\n?", Pattern.CASE_INSENSITIVE);
    private static final Pattern CODE_FENCE_CLOSE = Pattern.compile("\\r?\\n?\\s*```\\s*$");
    private static final Pattern VOCALIZATION_ONLY = Pattern.compile(
            "(?i)^[\\s,!?.~♪🎵'\"()\\-]*(?:(?:o+h+|a+h+|e+h+|u+h+|h*m+|la+|na+|da+|ya+|ye+a+h*|hey+|w+h*o+a+h*|ay+)[\\s,!?.~♪🎵'\"()\\-]*)+$");
    /** The model sometimes drops a quote around an index ({@code 42: "..."}), which strict JSON parsing rejects. */
    private static final Pattern FLAT_PAIR_RECOVERY = Pattern.compile(
            "[{,]\\s*\"?(\\d+)\"?\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");

    static Error lastError() { return lastError; }
    static String lastTrace() { return lastTrace; }

    /** True if at least one translation API key (DeepSeek or Groq) is configured. */
    static boolean hasKey(Context c) {
        return !deepseekKey(c).isEmpty() || !groqKey(c).isEmpty();
    }

    static boolean hasDeepSeekKey(Context c) {
        return !deepseekKey(c).isEmpty();
    }

    static boolean hasGroqKey(Context c) {
        return !groqKey(c).isEmpty();
    }

    static String deepseekKey(Context c) {
        if (c == null) c = Img.appContext;
        if (c == null) return "";
        String v = SecureVault.get(MainActivity.prefs(c), KEY_DEEPSEEK);
        return v == null ? "" : v.trim();
    }

    static void saveDeepSeekKey(Context c, String key) {
        if (c == null) c = Img.appContext;
        if (c == null) return;
        SecureVault.put(MainActivity.prefs(c), KEY_DEEPSEEK, key == null ? "" : key.trim());
    }

    static void removeDeepSeekKey(Context c) {
        if (c == null) c = Img.appContext;
        if (c == null) return;
        SecureVault.remove(MainActivity.prefs(c), KEY_DEEPSEEK);
    }

    static String groqKey(Context c) {
        if (c == null) c = Img.appContext;
        if (c == null) return "";
        SharedPreferences prefs = MainActivity.prefs(c);
        String v = SecureVault.get(prefs, KEY_GROQ);
        if (v != null && !v.trim().isEmpty()) {
            if (v.trim().startsWith("gsk_") || BuildSecrets.DEFAULT_GROQ_KEY.isEmpty()) {
                return v.trim();
            }
        }
        if (!prefs.getBoolean(PREF_KEY_CLEARED, false) && !BuildSecrets.DEFAULT_GROQ_KEY.isEmpty()) {
            String seed = BuildSecrets.DEFAULT_GROQ_KEY.trim();
            SecureVault.put(prefs, KEY_GROQ, seed);
            return seed;
        }
        return v == null ? "" : v.trim();
    }

    /** Back-compat aliases for Groq key. */
    static String apiKey(Context c) { return groqKey(c); }

    static void saveKey(Context c, String key) {
        if (c == null) c = Img.appContext;
        if (c == null) return;
        String trimmed = key == null ? "" : key.trim();
        // If user pastes a DeepSeek key (sk-...) in the quick dialog, store it as DeepSeek key automatically
        if (trimmed.startsWith("sk-") && !trimmed.startsWith("sk-or-")) {
            saveDeepSeekKey(c, trimmed);
            return;
        }
        saveGroqKey(c, trimmed);
    }

    static void saveGroqKey(Context c, String key) {
        if (c == null) c = Img.appContext;
        if (c == null) return;
        SharedPreferences prefs = MainActivity.prefs(c);
        prefs.edit().putBoolean(PREF_KEY_CLEARED, false).apply();
        SecureVault.put(prefs, KEY_GROQ, key == null ? "" : key.trim());
    }

    static void removeKey(Context c) { removeGroqKey(c); }

    static void removeGroqKey(Context c) {
        if (c == null) c = Img.appContext;
        if (c == null) return;
        SharedPreferences prefs = MainActivity.prefs(c);
        prefs.edit().putBoolean(PREF_KEY_CLEARED, true).apply();
        SecureVault.remove(prefs, KEY_GROQ);
    }

    static String modelLabel(String model) {
        if (MODEL_DEEPSEEK.equals(model)) return LABEL_DEEPSEEK;
        if (MODEL_GROQ_PRIMARY.equals(model)) return LABEL_GROQ_PRIMARY;
        if (MODEL_GROQ_FALLBACK.equals(model)) return LABEL_GROQ_FALLBACK;
        return model == null || model.isEmpty() ? LABEL_DEEPSEEK : model;
    }

    /** "ko" / "en" / "ja" — the app's language (other languages: English). */
    static String targetLang(Context c) {
        String l = "en";
        try { l = c.getResources().getConfiguration().getLocales().get(0).getLanguage(); } catch (Throwable ignored) {}
        return "ko".equals(l) || "ja".equals(l) ? l : "en";
    }

    static String targetLangName(String code) {
        if ("ko".equals(code)) return "Korean (한국어)";
        if ("ja".equals(code)) return "Japanese (日本語)";
        return "English";
    }

    /**
     * Attaches a permanently cached SQLite translation to {@code r} if present.
     * Fast local DB lookup (zero network). Returns true if cached translations were applied.
     */
    static boolean applyCached(Context c, String trackId, Lyrics.Result r) {
        if (c == null) c = Img.appContext;
        if (c == null || r == null || r.lines.isEmpty()) return false;
        String target = targetLang(c);
        String hash = LyricsTranslateDb.lyricsHash(r);
        LyricsTranslateDb.Entry cached = LyricsTranslateDb.find(c, trackId, target, hash, r.lines.size());
        if (cached == null) return false;
        boolean any = false;
        for (int i = 0; i < r.lines.size() && i < cached.lines.size(); i++) {
            String tr = cached.lines.get(i);
            r.lines.get(i).trans = (tr == null || tr.trim().isEmpty()) ? null : tr.trim();
            if (r.lines.get(i).trans != null) any = true;
        }
        if (any) r.transEngine = modelLabel(cached.model);
        return any;
    }

    static boolean translate(Context c, Lyrics.Result r) {
        return translate(c, null, null, null, r, false);
    }

    static boolean translate(Context c, String trackId, String title, String artist, Lyrics.Result r, boolean forceRefresh) {
        return translateWithOutcome(c, trackId, title, artist, r, forceRefresh).ok;
    }

    private static final class Route {
        final Provider provider;
        final String model;
        final String apiKey;
        final String effort;
        final int maxTokens;
        Route(Provider provider, String model, String apiKey, String effort, int maxTokens) {
            this.provider = provider;
            this.model = model;
            this.apiKey = apiKey;
            this.effort = effort;
            this.maxTokens = maxTokens;
        }
    }

    static Outcome translateWithOutcome(Context c, String trackId, String title, String artist, Lyrics.Result r, boolean forceRefresh) {
        return translateWithOutcome(c, trackId, title, artist, r, forceRefresh, null);
    }

    /** {@code onPart} (any thread, may be null) gets the lines translated so far, null where still open; the finished song is only returned. */
    static Outcome translateWithOutcome(Context c, String trackId, String title, String artist, Lyrics.Result r, boolean forceRefresh,
                                        java.util.function.Consumer<List<String>> onPart) {
        lastError = Error.NONE;
        if (c == null) c = Img.appContext;
        if (c == null || r == null || r.lines.isEmpty()) {
            lastError = Error.FAILED;
            return new Outcome(false, Error.FAILED, "empty lyrics");
        }

        String target = targetLang(c);
        int foreignCount = countForeignLines(r, target);
        if (foreignCount == 0) {
            lastError = Error.FAILED;
            return new Outcome(false, Error.FAILED, "no foreign lines");
        }
        int meaningfulCount = countMeaningfulForeignLines(r, target);

        String hash = LyricsTranslateDb.lyricsHash(r);
        if (!forceRefresh && applyCached(c, trackId, r)) {
            String tr = "SQLite cache hit (0ms, " + r.lines.size() + " lines)";
            lastTrace = tr;
            return new Outcome(true, Error.NONE, tr);
        }

        String dsKey = deepseekKey(c);
        String gqKey = groqKey(c);
        if (dsKey.isEmpty() && gqKey.isEmpty()) {
            lastError = Error.NO_KEY;
            return new Outcome(false, Error.NO_KEY, "no API key");
        }

        String systemPrompt = buildSystemPrompt(target);
        String userPrompt = buildUserPrompt(title, artist, target, r);
        int estPromptTokens = estimateTokens(systemPrompt) + estimateTokens(userPrompt);
        int estOutputTokens = Math.max(200, meaningfulCount * 24);
        String groqEffort = chooseReasoningEffort(estPromptTokens, estOutputTokens);
        int groqMaxTokens = Math.max(4096, Math.min(8192, estOutputTokens + ("medium".equals(groqEffort) ? 3500 : 1200)));

        List<Route> routes = new ArrayList<>(3);
        if (!dsKey.isEmpty()) {
            // Thinking counts towards max_tokens (11,111 seen for a 70-line song), so 8192 would cut long songs off.
            routes.add(new Route(Provider.DEEPSEEK, MODEL_DEEPSEEK, dsKey, "low", 32768));
        }
        if (!gqKey.isEmpty()) {
            routes.add(new Route(Provider.GROQ, MODEL_GROQ_PRIMARY, gqKey, groqEffort, groqMaxTokens));
            routes.add(new Route(Provider.GROQ, MODEL_GROQ_FALLBACK, gqKey, groqEffort, groqMaxTokens));
        }

        StringBuilder trace = new StringBuilder();
        boolean anyRateLimited = false;
        boolean anyInvalidKey = false;
        boolean allNetwork = true;
        Error lastAttemptErr = Error.FAILED;

        for (int idx = 0; idx < routes.size(); idx++) {
            Route rt = routes.get(idx);
            Attempt att = rt.provider == Provider.DEEPSEEK
                    ? callInParts(rt.model, rt.apiKey, systemPrompt, title, artist, rt.effort, rt.maxTokens, r, target, onPart)
                    : callModel(rt.provider, rt.model, rt.apiKey, systemPrompt, userPrompt,
                            rt.effort, rt.maxTokens, r, target, meaningfulCount);
            if (trace.length() > 0) trace.append('\n');
            trace.append('[').append(idx + 1).append("] ").append(att.traceLine);

            if (att.lines != null) {
                applyAndSave(c, trackId, target, hash, rt.model, title, artist, r, att.lines);
                lastTrace = trace.toString();
                return new Outcome(true, Error.NONE, lastTrace);
            }
            if (att.error == Error.INVALID_KEY) {
                anyInvalidKey = true;
                // Skip remaining routes on the SAME provider (same bad key), but still allow fallback to another provider
                boolean hasOtherProvider = false;
                for (int j = idx + 1; j < routes.size(); j++) {
                    if (routes.get(j).provider != rt.provider) { hasOtherProvider = true; break; }
                }
                if (!hasOtherProvider) {
                    lastError = Error.INVALID_KEY;
                    lastTrace = trace.toString();
                    return new Outcome(false, Error.INVALID_KEY, lastTrace);
                }
                // Advance past same-provider sibling models
                while (idx + 1 < routes.size() && routes.get(idx + 1).provider == rt.provider) idx++;
                continue;
            }
            if (att.error == Error.RATE_LIMITED) anyRateLimited = true;
            if (att.error != Error.NETWORK) allNetwork = false;
            lastAttemptErr = att.error;
        }

        Error err = anyInvalidKey ? Error.INVALID_KEY
                : (anyRateLimited ? Error.RATE_LIMITED : (allNetwork ? Error.NETWORK : lastAttemptErr));
        lastError = err;
        lastTrace = trace.toString();
        return new Outcome(false, err, lastTrace);
    }

    private static void applyAndSave(Context c, String trackId, String target, String hash, String model,
                                     String title, String artist, Lyrics.Result r, List<String> lines) {
        for (int i = 0; i < r.lines.size() && i < lines.size(); i++) {
            String tr = lines.get(i);
            r.lines.get(i).trans = (tr == null || tr.trim().isEmpty()) ? null : tr.trim();
        }
        r.transEngine = modelLabel(model);
        LyricsTranslateDb.put(c, trackId, target, hash, model, title, artist, lines);
    }

    static final class Attempt {
        final List<String> lines;
        final Error error;
        final String traceLine;
        Attempt(List<String> lines, Error error, String traceLine) {
            this.lines = lines;
            this.error = error;
            this.traceLine = traceLine;
        }
    }

    private static final class StreamResult {
        final int code;
        final String content;
        final String errorBody;
        final String finishReason;
        final long ttfbMs;
        final long genMs;
        final int promptTokens;
        final int completionTokens;
        final int reasoningTokens;
        final int totalTokens;

        StreamResult(int code, String content, String errorBody, String finishReason, long ttfbMs, long genMs,
                     int promptTokens, int completionTokens, int reasoningTokens, int totalTokens) {
            this.code = code;
            this.content = content;
            this.errorBody = errorBody;
            this.finishReason = finishReason;
            this.ttfbMs = ttfbMs;
            this.genMs = genMs;
            this.promptTokens = promptTokens;
            this.completionTokens = completionTokens;
            this.reasoningTokens = reasoningTokens;
            this.totalTokens = totalTokens;
        }
    }

    /** Estimates token count from mixed-script text (CJK/Hangul/kana ~1.25 tok/char, Latin/ASCII ~0.30 tok/char). */
    static int estimateTokens(String text) {
        if (text == null || text.isEmpty()) return 0;
        double est = 0.0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if ((ch >= 0xAC00 && ch <= 0xD7A3) || (ch >= 0x3040 && ch <= 0x30FF) || (ch >= 0x4E00 && ch <= 0x9FFF)) {
                est += 1.25;
            } else if (ch > 0x7F) {
                est += 0.85;
            } else {
                est += 0.30;
            }
        }
        return Math.max(1, (int) Math.ceil(est));
    }

    /**
     * Selects {@code medium} vs {@code low} reasoning effort for Groq's 8,000 TPM free-tier budget
     * (reserving ~2,400 tokens for medium reasoning + safety margin).
     */
    static String chooseReasoningEffort(int estPromptTokens, int estOutputTokens) {
        int projectedMedium = estPromptTokens + estOutputTokens + 2400;
        return projectedMedium <= 6200 ? "medium" : "low";
    }

    // ---------------------------------------------------------------- long songs in parallel parts (DeepSeek)
    private static final int PART_LINES = 12, MAX_PARTS = 6;

    /** For each line, the first line with the same text (itself if new); -1 if there is nothing to translate. */
    static int[] firstSame(Lyrics.Result r, String target) {
        int[] first = new int[r.lines.size()];
        java.util.Map<String, Integer> seen = new java.util.HashMap<>();
        for (int i = 0; i < first.length; i++) {
            String t = r.lines.get(i).text == null ? "" : r.lines.get(i).text.trim();
            if (t.length() < 2 || !hasLetters(t) || alreadyIn(t, target) || VOCALIZATION_ONLY.matcher(t).matches()) { first[i] = -1; continue; }
            Integer old = seen.putIfAbsent(t.toLowerCase(Locale.ROOT), i);
            first[i] = old == null ? i : old;
        }
        return first;
    }

    /** Splits the distinct lines into parts of about {@link #PART_LINES}, cutting at a pause between stanzas when one is near. */
    static List<List<Integer>> splitParts(Lyrics.Result r, int[] first) {
        List<Integer> todo = new ArrayList<>();
        for (int i = 0; i < first.length; i++) if (first[i] == i) todo.add(i);
        int parts = Math.max(1, Math.min(MAX_PARTS, Math.round(todo.size() / (float) PART_LINES)));
        List<List<Integer>> out = new ArrayList<>();
        int from = 0;
        for (int p = 1; p <= parts; p++) {
            int cut = todo.size();
            if (p < parts) {
                int even = Math.round(todo.size() * p / (float) parts);
                cut = even;
                for (int d = 0; d <= 4; d++) {
                    if (startsStanza(r, todo, even - d, from)) { cut = even - d; break; }
                    if (startsStanza(r, todo, even + d, from)) { cut = even + d; break; }
                }
            }
            if (cut > from) out.add(new ArrayList<>(todo.subList(from, cut)));
            from = Math.max(from, cut);
        }
        return out;
    }

    private static boolean startsStanza(Lyrics.Result r, List<Integer> todo, int k, int from) {
        if (k <= from || k >= todo.size()) return false;
        int i = todo.get(k);
        return todo.get(k - 1) != i - 1 || pauseBefore(r, i);
    }

    private static boolean pauseBefore(Lyrics.Result r, int i) {
        if (i <= 0 || !r.synced) return false;
        Lyrics.Line l = r.lines.get(i), prev = r.lines.get(i - 1);
        return (prev.endTime > prev.time ? l.time - prev.endTime : l.time - prev.time) >= 5000L;
    }

    /**
     * The model thinks through every line, so the wait grows with the song (about a minute for 50+ lines). Repeated lines
     * are asked once and copied; longer songs go out as parallel requests that each see the whole song as context.
     * Measured in v324 (two songs of about 70 lines): 22 s as one request, 20 s in parts of 20, 13 s in parts of 12, with
     * about the same number of wrong lines. Thinking off takes 6 s but had more than twice the wrong lines (8 songs).
     */
    static Attempt callInParts(String model, String apiKey, String systemPrompt, String title, String artist,
                               String effort, int maxTokens, Lyrics.Result r, String target,
                               java.util.function.Consumer<List<String>> onPart) {
        long t0 = System.currentTimeMillis();
        int[] first = firstSame(r, target);
        List<List<Integer>> parts = splitParts(r, first);
        if (parts.isEmpty()) return new Attempt(null, Error.FAILED, model + " | nothing to translate");
        Attempt[] got = new Attempt[parts.size()];
        String[] byFirst = new String[first.length];   // guarded by itself: parts finish on their own threads
        int[] open = {parts.size()};
        Thread[] threads = new Thread[parts.size()];
        for (int p = 0; p < got.length; p++) {
            final int k = p;
            threads[p] = new Thread(() -> {
                List<Integer> ask = parts.get(k);
                String prompt = buildUserPrompt(title, artist, target, r) + partInstruction(ask, r.lines.size(), got.length);
                got[k] = callModel(Provider.DEEPSEEK, model, apiKey, systemPrompt, prompt, effort, maxTokens, r, target, ask.size());
                if (got[k].lines == null && (got[k].error == Error.NETWORK || got[k].error == Error.FAILED))
                    got[k] = callModel(Provider.DEEPSEEK, model, apiKey, systemPrompt, prompt, effort, maxTokens, r, target, ask.size());
                synchronized (byFirst) {
                    open[0]--;
                    if (got[k].lines == null) return;
                    for (int i : ask) byFirst[i] = got[k].lines.get(i);
                    if (onPart != null && open[0] > 0) onPart.accept(spread(first, byFirst));
                }
            }, "lyrics-part-" + p);
            threads[p].start();
        }
        try {
            for (Thread t : threads) t.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Attempt(null, Error.FAILED, model + " | interrupted");
        }
        StringBuilder trace = new StringBuilder(model + " | " + got.length + " parts | total=" + (System.currentTimeMillis() - t0) + "ms");
        Attempt bad = null;
        for (int p = 0; p < got.length; p++) {
            trace.append("\n  (").append(p + 1).append(") ").append(got[p].traceLine);
            if (got[p].lines == null) bad = got[p];
        }
        if (bad != null) return new Attempt(null, bad.error, trace.toString());
        return new Attempt(spread(first, byFirst), Error.NONE, trace.toString());
    }

    /** Copies each translation to every line with the same text. */
    private static List<String> spread(int[] first, String[] byFirst) {
        List<String> out = new ArrayList<>(first.length);
        for (int f : first) out.add(f < 0 ? null : byFirst[f]);
        return out;
    }

    static String partInstruction(List<Integer> ask, int total, int parts) {
        if (ask.size() == total) return "";
        StringBuilder sb = new StringBuilder("\nTranslate ONLY these line indices: ");
        for (int k = 0; k < ask.size(); k++) sb.append(k == 0 ? "" : ", ").append(ask.get(k));
        sb.append(". The other lines are context (repeats, or translated separately): leave them out.");
        if (parts > 1) sb.append(" Judge the speaker and speech level from the whole song, so that all parts read as one translation; when in doubt use casual speech (반말 in Korean).");
        return sb.append('\n').toString();
    }

    // ---------------------------------------------------------------- OpenAI-compatible SSE client (DeepSeek & Groq)
    static Attempt callGroqModel(String model, String apiKey, String systemPrompt, String userPrompt,
                                 String reasoningEffort, int maxTokens, Lyrics.Result r, String target, int meaningfulCount) {
        return callModel(Provider.GROQ, model, apiKey, systemPrompt, userPrompt, reasoningEffort, maxTokens, r, target, meaningfulCount);
    }

    static Attempt callModel(Provider provider, String model, String apiKey, String systemPrompt, String userPrompt,
                             String reasoningEffort, int maxTokens, Lyrics.Result r, String target, int meaningfulCount) {
        long t0 = System.currentTimeMillis();
        int retries = 0;
        String eff = (reasoningEffort == null || reasoningEffort.isEmpty())
                ? (provider == Provider.DEEPSEEK ? "low" : "medium")
                : reasoningEffort;
        String endpoint = provider == Provider.DEEPSEEK ? DEEPSEEK_ENDPOINT : GROQ_ENDPOINT;
        try {
            String payload = buildRequestJson(provider, model, systemPrompt, userPrompt, eff, maxTokens, true);
            StreamResult res = sendStream(endpoint, apiKey, payload);
            if (res.code == 400 && isOptionalParamError(res.errorBody)) {
                retries++;
                payload = buildRequestJson(provider, model, systemPrompt, userPrompt, eff, maxTokens, false);
                res = sendStream(endpoint, apiKey, payload);
            }
            if (res.code == 401 || res.code == 403) {
                String line = formatTrace(model, eff, res.code, retries, res.ttfbMs, res.genMs, "", "", "INVALID_KEY: " + shortErr(res.errorBody));
                logLine(line);
                return new Attempt(null, Error.INVALID_KEY, line);
            }
            if (res.code == 402) {
                String line = formatTrace(model, eff, res.code, retries, res.ttfbMs, res.genMs, "", "", "INSUFFICIENT_BALANCE: " + shortErr(res.errorBody));
                logLine(line);
                return new Attempt(null, Error.FAILED, line);
            }
            if (res.code == 429) {
                String line = formatTrace(model, eff, res.code, retries, res.ttfbMs, res.genMs, "", "", "RATE_LIMITED: " + shortErr(res.errorBody));
                logLine(line);
                return new Attempt(null, Error.RATE_LIMITED, line);
            }
            if (res.code != 200) {
                String line = formatTrace(model, eff, res.code, retries, res.ttfbMs, res.genMs, "", "", "HTTP_ERR: " + shortErr(res.errorBody));
                logLine(line);
                return new Attempt(null, Error.FAILED, line);
            }

            String tokInfo = formatUsage(res.promptTokens, res.completionTokens, res.reasoningTokens, res.totalTokens);
            if (res.content == null || res.content.trim().isEmpty()) {
                String line = formatTrace(model, eff, 200, retries, res.ttfbMs, res.genMs, res.finishReason, tokInfo, "EMPTY_CONTENT");
                logLine(line);
                return new Attempt(null, Error.FAILED, line);
            }
            return evaluateParsed(model, eff, 200, retries, res.ttfbMs, res.genMs, res.finishReason, tokInfo, res.content, r, target, meaningfulCount);
        } catch (java.io.IOException ioe) {
            long elapsed = System.currentTimeMillis() - t0;
            String line = formatTrace(model, eff, -1, retries, elapsed, 0L, "", "", "NET_ERR: " + ioe.getClass().getSimpleName()
                    + (ioe.getMessage() != null ? "(" + ioe.getMessage() + ")" : ""));
            logLine(line);
            return new Attempt(null, Error.NETWORK, line);
        } catch (Throwable t) {
            long elapsed = System.currentTimeMillis() - t0;
            String line = formatTrace(model, eff, -1, retries, elapsed, 0L, "", "", "ERR: " + t.getClass().getSimpleName());
            logLine(line);
            return new Attempt(null, Error.FAILED, line);
        }
    }

    private static StreamResult sendStream(String endpoint, String apiKey, String requestJson) throws Exception {
        Transport t = testTransport;
        if (t != null) {
            HttpReply rep = t.post(endpoint, apiKey, requestJson);
            if (rep.code != 200) {
                return new StreamResult(rep.code, null, rep.body, "", rep.ttfbMs, rep.genMs, 0, 0, 0, 0);
            }
            return parsePayloadOrSse(rep.body, rep.ttfbMs, rep.genMs);
        }

        long t0 = System.currentTimeMillis();
        HttpURLConnection h = (HttpURLConnection) new URL(endpoint).openConnection();
        h.setInstanceFollowRedirects(false);
        h.setConnectTimeout(10_000);
        h.setReadTimeout(30_000);
        h.setDoOutput(true);
        h.setRequestMethod("POST");
        h.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        h.setRequestProperty("Accept", "text/event-stream, application/json");
        h.setRequestProperty("Authorization", "Bearer " + apiKey);
        h.setRequestProperty("User-Agent", "NowAndThen/" + MainActivity.VERSION + " (Android)");
        try {
            try (OutputStream o = h.getOutputStream()) {
                o.write(requestJson.getBytes(StandardCharsets.UTF_8));
            }
            int code = h.getResponseCode();
            long headerMs = System.currentTimeMillis() - t0;
            if (code != 200) {
                String errBody = Spotify.read(h.getErrorStream());
                long totalMs = System.currentTimeMillis() - t0;
                return new StreamResult(code, null, errBody, "", headerMs, Math.max(0L, totalMs - headerMs), 0, 0, 0, 0);
            }

            StringBuilder textOut = new StringBuilder();
            StringBuilder rawFallback = new StringBuilder();
            String finishReason = "";
            int[] usage = new int[4]; // [prompt, completion, reasoning, total]
            long firstChunkAt = -1L;
            boolean sawSse = false;

            try (BufferedReader br = new BufferedReader(new InputStreamReader(h.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.startsWith("data:")) {
                        sawSse = true;
                        String data = line.substring(5).trim();
                        if (data.isEmpty() || "[DONE]".equals(data)) continue;
                        try {
                            JSONObject chunk = new JSONObject(data);
                            extractUsage(chunk, usage);
                            JSONArray choices = chunk.optJSONArray("choices");
                            if (choices != null && choices.length() > 0) {
                                JSONObject ch = choices.optJSONObject(0);
                                if (ch != null) {
                                    JSONObject delta = ch.optJSONObject("delta");
                                    if (delta != null) {
                                        // Only collect visible content; ignore DeepSeek delta.reasoning_content
                                        String part = delta.optString("content", "");
                                        if (!part.isEmpty() && !"null".equals(part)) {
                                            if (firstChunkAt < 0) firstChunkAt = System.currentTimeMillis();
                                            textOut.append(part);
                                        }
                                    }
                                    String fr = ch.optString("finish_reason", "");
                                    if (fr != null && !fr.isEmpty() && !"null".equals(fr)) finishReason = fr;
                                }
                            }
                        } catch (Throwable ignored) {}
                    } else if (!sawSse) {
                        rawFallback.append(line).append('\n');
                    }
                }
            }

            long endAt = System.currentTimeMillis();
            if (!sawSse && rawFallback.length() > 0) {
                return parsePayloadOrSse(rawFallback.toString(), headerMs, Math.max(0L, endAt - t0 - headerMs));
            }
            long ttfb = firstChunkAt >= 0 ? (firstChunkAt - t0) : headerMs;
            long gen = firstChunkAt >= 0 ? Math.max(0L, endAt - firstChunkAt) : Math.max(0L, endAt - t0 - headerMs);
            return new StreamResult(200, textOut.toString(), "", finishReason, ttfb, gen,
                    usage[0], usage[1], usage[2], usage[3]);
        } finally {
            h.disconnect();
        }
    }

    private static void extractUsage(JSONObject chunk, int[] usage) {
        if (chunk == null) return;
        JSONObject u = chunk.optJSONObject("usage");
        if (u == null) {
            JSONObject xg = chunk.optJSONObject("x_groq");
            if (xg != null) u = xg.optJSONObject("usage");
        }
        if (u == null) return;
        int pt = u.optInt("prompt_tokens", 0);
        int ct = u.optInt("completion_tokens", 0);
        int tt = u.optInt("total_tokens", 0);
        JSONObject det = u.optJSONObject("completion_tokens_details");
        int rt = det == null ? 0 : det.optInt("reasoning_tokens", 0);
        if (pt > 0) usage[0] = pt;
        if (ct > 0) usage[1] = ct;
        if (rt > 0) usage[2] = rt;
        if (tt > 0) usage[3] = tt;
    }

    /** Parses either an OpenAI-compatible SSE stream string or a standard non-streaming JSON chat response. */
    static StreamResult parsePayloadOrSse(String body, long ttfbMs, long genMs) throws Exception {
        if (body == null) return new StreamResult(200, null, "", "", ttfbMs, genMs, 0, 0, 0, 0);
        String trimmed = body.trim();
        int[] usage = new int[4];
        if (trimmed.contains("\ndata:") || trimmed.startsWith("data:")) {
            StringBuilder textOut = new StringBuilder();
            String finishReason = "";
            for (String line : trimmed.split("\n")) {
                if (!line.startsWith("data:")) continue;
                String data = line.substring(5).trim();
                if (data.isEmpty() || "[DONE]".equals(data)) continue;
                JSONObject chunk = new JSONObject(data);
                extractUsage(chunk, usage);
                JSONArray choices = chunk.optJSONArray("choices");
                if (choices != null && choices.length() > 0) {
                    JSONObject ch = choices.optJSONObject(0);
                    if (ch != null) {
                        JSONObject delta = ch.optJSONObject("delta");
                        if (delta != null) {
                            String part = delta.optString("content", "");
                            if (!part.isEmpty() && !"null".equals(part)) textOut.append(part);
                        }
                        String fr = ch.optString("finish_reason", "");
                        if (fr != null && !fr.isEmpty() && !"null".equals(fr)) finishReason = fr;
                    }
                }
            }
            return new StreamResult(200, textOut.toString(), "", finishReason, ttfbMs, genMs,
                    usage[0], usage[1], usage[2], usage[3]);
        }
        JSONObject root = new JSONObject(trimmed);
        extractUsage(root, usage);
        String content = extractMessageContent(trimmed);
        String fr = extractFinishReason(trimmed);
        return new StreamResult(200, content, "", fr, ttfbMs, genMs,
                usage[0], usage[1], usage[2], usage[3]);
    }

    private static Attempt evaluateParsed(String model, String effort, int code, int retries, long ttfbMs, long genMs,
                                          String finishReason, String tokInfo, String content,
                                          Lyrics.Result r, String target, int meaningfulCount) {
        List<String> parsed = parseResponse(content, r, target);
        if (parsed == null) {
            String line = formatTrace(model, effort, code, retries, ttfbMs, genMs, finishReason, tokInfo,
                    "PARSE_FAIL (len=" + content.length() + ")");
            logLine(line);
            return new Attempt(null, Error.FAILED, line);
        }
        int translated = 0;
        for (String s : parsed) if (s != null && !s.isEmpty()) translated++;
        int minNeed = meaningfulCount >= 6 ? Math.max(2, meaningfulCount / 5) : 1;
        if (translated < minNeed) {
            String line = formatTrace(model, effort, code, retries, ttfbMs, genMs, finishReason, tokInfo,
                    "COVERAGE_FAIL (" + translated + "/" + meaningfulCount + ", min=" + minNeed + ")");
            logLine(line);
            return new Attempt(null, Error.FAILED, line);
        }
        String line = formatTrace(model, effort, code, retries, ttfbMs, genMs, finishReason, tokInfo,
                "OK (" + translated + "/" + meaningfulCount + " lines)");
        logLine(line);
        return new Attempt(parsed, Error.NONE, line);
    }

    private static String formatUsage(int promptTok, int compTok, int reasonTok, int totalTok) {
        if (promptTok <= 0 && compTok <= 0 && totalTok <= 0) return "";
        int outTok = reasonTok > 0 && compTok >= reasonTok ? (compTok - reasonTok) : compTok;
        StringBuilder sb = new StringBuilder();
        sb.append("tok(in=").append(promptTok);
        if (reasonTok > 0) sb.append(",think=").append(reasonTok);
        sb.append(",out=").append(outTok);
        sb.append(",tot=").append(totalTok > 0 ? totalTok : (promptTok + compTok)).append(')');
        return sb.toString();
    }

    private static String formatTrace(String model, String effort, int code, int retries, long ttfbMs, long genMs,
                                      String finishReason, String tokInfo, String status) {
        StringBuilder sb = new StringBuilder(140);
        sb.append(model)
                .append(" | effort=").append(effort)
                .append(" | HTTP ").append(code)
                .append(" | retry=").append(retries)
                .append(" | ttfb=").append(ttfbMs).append("ms")
                .append(" | gen=").append(genMs).append("ms")
                .append(" | total=").append(ttfbMs + genMs).append("ms");
        if (finishReason != null && !finishReason.isEmpty()) sb.append(" | finish=").append(finishReason);
        if (tokInfo != null && !tokInfo.isEmpty()) sb.append(" | ").append(tokInfo);
        sb.append(" | ").append(status);
        return sb.toString();
    }

    private static void logLine(String line) {
        try { PlaybackLog.addAndFlush("TRANSLATE", line); } catch (Throwable ignored) {}
    }

    private static String shortErr(String body) {
        if (body == null || body.isEmpty()) return "err";
        try {
            JSONObject e = new JSONObject(body).optJSONObject("error");
            if (e != null) {
                String s = e.optString("type", "") + " " + e.optString("message", "");
                s = s.trim();
                if (!s.isEmpty()) return s.length() > 90 ? s.substring(0, 90) : s;
            }
        } catch (Throwable ignored) {}
        String t = body.replace('\n', ' ').trim();
        return t.length() > 90 ? t.substring(0, 90) : t;
    }

    private static boolean isOptionalParamError(String body) {
        if (body == null) return false;
        String lower = body.toLowerCase(Locale.ROOT);
        return lower.contains("reasoning_format") || lower.contains("reasoning_effort")
                || lower.contains("include_reasoning") || lower.contains("response_format")
                || lower.contains("stream_options") || lower.contains("thinking");
    }

    static String buildRequestJson(Provider provider, String model, String systemPrompt, String userPrompt,
                                   String reasoningEffort, int maxTokens, boolean includeOptionalParams) throws Exception {
        JSONObject req = new JSONObject();
        req.put("model", model);
        req.put("stream", true);
        req.put("response_format", new JSONObject().put("type", "json_object"));
        if (provider == Provider.DEEPSEEK) {
            req.put("max_tokens", maxTokens);
            // always explicit: without it DeepSeek thinks at "high"
            boolean think = !EFFORT_NONE.equals(reasoningEffort);
            req.put("thinking", new JSONObject().put("type", think ? "enabled" : "disabled"));
            if (think) req.put("reasoning_effort", (reasoningEffort == null || reasoningEffort.isEmpty()) ? "low" : reasoningEffort);
            if (includeOptionalParams) req.put("stream_options", new JSONObject().put("include_usage", true));
        } else {
            req.put("temperature", 0.3);
            req.put("max_completion_tokens", maxTokens);
            if (includeOptionalParams) {
                req.put("stream_options", new JSONObject().put("include_usage", true));
                req.put("reasoning_effort", (reasoningEffort == null || reasoningEffort.isEmpty()) ? "medium" : reasoningEffort);
                req.put("reasoning_format", "hidden");
            }
        }
        JSONArray messages = new JSONArray();
        messages.put(new JSONObject().put("role", "system").put("content", systemPrompt));
        messages.put(new JSONObject().put("role", "user").put("content", userPrompt));
        req.put("messages", messages);
        return req.toString();
    }

    // ---------------------------------------------------------------- Whole-song context prompt & parser
    static String buildSystemPrompt(String targetLang) {
        String langName = targetLangName(targetLang);
        // Kept short on purpose: a long rule list (v322) made the model think longer over every line.
        String feel = "ko".equals(targetLang)
                ? "Just make it sound the way a Korean who really gets the slang would say it: keep the vibe and attitude, not the dictionary words (\"she bad-bad\" is praise, not \"나쁜\"). "
                : "Just make it sound the way a native who really gets the slang would say it: keep the vibe and attitude, not the dictionary words. ";
        return "Translate these song lyrics into natural " + langName + ". " + feel
                + "Don't censor. Don't overthink it, go with your first natural instinct.\n"
                + "Skip lines already in " + langName + " and pure vocalizations. "
                + "Output ONLY a flat JSON object from line index to translation: {\"0\":\"...\",\"1\":\"...\"}";
    }

    static String buildUserPrompt(String title, String artist, String targetLang, Lyrics.Result r) {
        StringBuilder sb = new StringBuilder(r.lines.size() * 48 + 160);
        if (title != null && !title.trim().isEmpty()) {
            sb.append("Song: ").append(title.trim());
            if (artist != null && !artist.trim().isEmpty()) sb.append(" — ").append(artist.trim());
            sb.append('\n');
        }
        sb.append("Target language: ").append(targetLangName(targetLang)).append('\n');
        sb.append("Total lines: ").append(r.lines.size()).append('\n');
        if (LyricsUncensor.count(r) > 0) sb.append("Masked words like **** are censored swearing: translate what was meant, without asterisks.\n");
        sb.append('\n');
        for (int i = 0; i < r.lines.size(); i++) {
            Lyrics.Line l = r.lines.get(i);
            if (pauseBefore(r, i)) sb.append('\n');
            sb.append('[').append(i).append(']');
            if (r.synced && l.time >= 0) {
                long sec = l.time / 1000L;
                sb.append(" (").append(String.format(Locale.US, "%02d:%02d", sec / 60L, sec % 60L)).append(')');
            }
            sb.append(' ').append(l.text == null ? "" : l.text.trim()).append('\n');
        }
        return sb.toString();
    }

    static String extractMessageContent(String responseBody) throws Exception {
        JSONObject root = new JSONObject(responseBody);
        JSONArray choices = root.optJSONArray("choices");
        if (choices == null || choices.length() == 0) return null;
        JSONObject msg = choices.getJSONObject(0).optJSONObject("message");
        if (msg == null) return null;
        return msg.optString("content", null);
    }

    private static String extractFinishReason(String responseBody) {
        try {
            JSONArray choices = new JSONObject(responseBody).optJSONArray("choices");
            if (choices != null && choices.length() > 0) return choices.getJSONObject(0).optString("finish_reason", "");
        } catch (Throwable ignored) {}
        return "";
    }

    /**
     * Parses the LLM JSON response into a list of length {@code r.lines.size()}, aligned 1:1 with original
     * timestamp indices. Handles optional {@code <think>} blocks, markdown fences, {@code lines} object arrays,
     * string arrays, flat index maps, and truncated flat JSON recovery defensively.
     */
    static List<String> parseResponse(String rawContent, Lyrics.Result r, String targetLang) {
        if (rawContent == null || r == null || r.lines.isEmpty()) return null;
        String s = THINK_BLOCK.matcher(rawContent).replaceAll("").trim();
        s = CODE_FENCE_OPEN.matcher(s).replaceFirst("");
        s = CODE_FENCE_CLOSE.matcher(s).replaceFirst("").trim();

        int n = r.lines.size();
        String[] mapped = new String[n];
        boolean parsed = false;

        int start = s.indexOf('{');
        int end = s.lastIndexOf('}');
        if (start >= 0 && end > start) {
            try {
                JSONObject obj = new JSONObject(s.substring(start, end + 1));
                JSONArray arr = obj.optJSONArray("lines");
                if (arr == null) arr = obj.optJSONArray("translations");
                if (arr != null) {
                    for (int k = 0; k < arr.length(); k++) {
                        Object item = arr.opt(k);
                        if (item instanceof JSONObject) {
                            JSONObject lo = (JSONObject) item;
                            int idx = lo.has("i") ? lo.optInt("i", -1) : lo.optInt("index", -1);
                            String txt = lo.has("t") ? lo.optString("t", "") : lo.optString("text", lo.optString("translation", ""));
                            if (idx >= 0 && idx < n) mapped[idx] = txt;
                        } else if (item instanceof String && k < n) {
                            mapped[k] = (String) item;
                        }
                    }
                    parsed = true;
                } else {
                    JSONObject mapObj = obj.optJSONObject("t");
                    if (mapObj == null) mapObj = obj;
                    Iterator<String> keys = mapObj.keys();
                    while (keys.hasNext()) {
                        String k = keys.next();
                        try {
                            int idx = Integer.parseInt(k.replace("\"", "").trim());
                            if (idx >= 0 && idx < n) mapped[idx] = mapObj.optString(k, "");
                        } catch (NumberFormatException ignored) {}
                    }
                    parsed = true;
                }
            } catch (Exception ignored) {}
        }

        if (!parsed && start >= 0) {
            Matcher m = FLAT_PAIR_RECOVERY.matcher(s.substring(start));
            int recovered = 0;
            while (m.find()) {
                try {
                    int idx = Integer.parseInt(m.group(1));
                    if (idx >= 0 && idx < n) {
                        mapped[idx] = unescapeJsonString(m.group(2));
                        recovered++;
                    }
                } catch (Exception ignored) {}
            }
            if (recovered > 0) parsed = true;
        }
        if (!parsed) return null;

        List<String> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            String orig = r.lines.get(i).text == null ? "" : r.lines.get(i).text.trim();
            String tr = mapped[i] == null ? "" : mapped[i].trim();
            if (tr.isEmpty() || orig.length() < 2 || !hasLetters(orig) || alreadyIn(orig, targetLang) || tr.equalsIgnoreCase(orig)) {
                out.add(null);
            } else {
                out.add(tr);
            }
        }
        return out;
    }

    private static String unescapeJsonString(String raw) {
        if (raw == null || raw.indexOf('\\') < 0) return raw;
        try {
            return new JSONObject("{\"v\":\"" + raw + "\"}").getString("v");
        } catch (Exception e) {
            return raw.replace("\\\"", "\"").replace("\\n", " ").replace("\\\\", "\\");
        }
    }

    static int countForeignLines(Lyrics.Result r, String targetLang) {
        if (r == null) return 0;
        int n = 0;
        for (Lyrics.Line l : r.lines) {
            String t = l.text == null ? "" : l.text.trim();
            if (t.length() >= 2 && hasLetters(t) && !alreadyIn(t, targetLang)) n++;
        }
        return n;
    }

    static int countMeaningfulForeignLines(Lyrics.Result r, String targetLang) {
        if (r == null) return 0;
        int n = 0;
        for (Lyrics.Line l : r.lines) {
            String t = l.text == null ? "" : l.text.trim();
            if (t.length() >= 2 && hasLetters(t) && !alreadyIn(t, targetLang) && !VOCALIZATION_ONLY.matcher(t).matches()) n++;
        }
        return n;
    }

    static boolean alreadyIn(String s, String lang) {
        int letters = 0, hit = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (!Character.isLetter(ch)) continue;
            letters++;
            if ("ko".equals(lang) && ch >= 0xAC00 && ch <= 0xD7A3) hit++;
            else if ("ja".equals(lang) && ((ch >= 0x3040 && ch <= 0x30FF) || (ch >= 0x4E00 && ch <= 0x9FFF))) hit++;
            else if ("en".equals(lang) && ch < 0x250) hit++;
        }
        return letters > 0 && hit * 2 > letters;
    }

    static boolean hasLetters(String s) {
        for (int i = 0; i < s.length(); i++) if (Character.isLetter(s.charAt(i))) return true;
        return false;
    }

    /** Script of the source text (kept as a utility helper). */
    static String guessLang(List<String> lines) {
        int kana = 0, hangul = 0, han = 0, latin = 0;
        for (String s : lines) for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= 0x3040 && ch <= 0x30FF) kana++;
            else if (ch >= 0xAC00 && ch <= 0xD7A3) hangul++;
            else if (ch >= 0x4E00 && ch <= 0x9FFF) han++;
            else if (Character.isLetter(ch) && ch < 0x250) latin++;
        }
        if (kana > 0 && kana + han >= latin) return "ja";
        if (hangul > latin && hangul > han) return "ko";
        if (han > latin) return "zh";
        return "en";
    }
}
