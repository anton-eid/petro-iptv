package com.petro.iptv;

import org.json.JSONException;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.util.Locale;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;

/** Tiny HTTP helper: no libraries, small memory, old-Android friendly. */
final class Http {

    private static final String UA = "PetroIPTV/1.0";

    private Http() { }

    /** Accepts what a person might paste: with or without a scheme, trailing slash, player_api.php tail. */
    static String normalizeBase(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) return "";
        String lower = s.toLowerCase(Locale.US);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            s = "https://" + s;
        }
        int cut = s.toLowerCase(Locale.US).indexOf("/player_api.php");
        if (cut > 0) s = s.substring(0, cut);
        cut = s.toLowerCase(Locale.US).indexOf("/get.php");
        if (cut > 0) s = s.substring(0, cut);
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    /**
     * The addresses worth trying for what he typed. A scheme he typed himself is used
     * exactly as typed - never switched to plain http. A bare host has no scheme and
     * often no port, so the usual Xtream shapes are tried in turn.
     */
    static java.util.List<String> candidates(String raw) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) return out;
        int cut = s.toLowerCase(Locale.US).indexOf("/player_api.php");
        if (cut > 0) s = s.substring(0, cut);
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        String lower = s.toLowerCase(Locale.US);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            out.add(s);
            return out;
        }
        String hostPart = s;
        int slash = hostPart.indexOf('/');
        if (slash > 0) hostPart = hostPart.substring(0, slash);
        if (hostPart.lastIndexOf(':') > 0) {
            out.add("http://" + s);
            out.add("https://" + s);
        } else {
            out.add("http://" + s + ":8080");
            out.add("http://" + s + ":25461");
            out.add("http://" + s + ":2086");
            out.add("https://" + s + ":8080");
            out.add("https://" + s + ":25461");
            out.add("https://" + s + ":2086");
        }
        return out;
    }

    static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    static String get(String url) throws Exception {
        return get(url, 15000, 20000);
    }

    static String get(String url, int connectMs, int readMs) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(connectMs);
        c.setReadTimeout(readMs);
        c.setUseCaches(false);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", "application/json,text/plain,*/*");
        if (c instanceof HttpsURLConnection) enableTls12((HttpsURLConnection) c);
        try {
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String body = readAll(in);
            if (body.isEmpty() && code >= 400) throw new Exception("The server answered with an error (HTTP " + code + ").");
            return body;
        } finally {
            c.disconnect();
        }
    }


    static byte[] getBytes(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setUseCaches(true);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", UA);
        if (c instanceof HttpsURLConnection) enableTls12((HttpsURLConnection) c);
        try {
            int code = c.getResponseCode();
            if (code >= 400) throw new Exception("HTTP " + code);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream(32768);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            in.close();
            return out.toByteArray();
        } finally {
            c.disconnect();
        }
    }

    private static void enableTls12(HttpsURLConnection c) {
        try {
            SSLContext ctx = SSLContext.getInstance("TLSv1.2");
            ctx.init(null, null, null);
            c.setSSLSocketFactory(ctx.getSocketFactory());
        } catch (Throwable ignored) {
            // Old device: keep the platform default and let the caller report a TLS failure.
        }
    }

    private static String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream(16384);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        in.close();
        return new String(out.toByteArray(), "UTF-8");
    }

    /** A sentence a person can act on, not a stack trace. */
    static String describe(Throwable t) {
        if (t == null) return "Something went wrong.";
        if (t instanceof UnknownHostException) return "Server not found. Check the URL.";
        if (t instanceof SSLException) {
            return "The secure (https) connection failed: the television does not trust this server's certificate, "
                    + "and Android 5 has an old list of trusted certificates. Check the address with your provider "
                    + "and type it exactly as they sent it.";
        }
        if (t instanceof SocketTimeoutException) return "The server took too long to answer. Check your internet and try again.";
        if (t instanceof ConnectException) return "Could not connect to the server. Check the URL and the port.";
        if (t instanceof JSONException) return "That address answered, but not like an IPTV server. Check the URL.";
        String m = t.getMessage();
        return m == null || m.isEmpty() ? "Something went wrong." : m;
    }
}
