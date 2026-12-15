package com.therajesh.agent;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.Charset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Direct WiFi auto-print to a network printer over IPP (RFC 8010/8011),
 * e.g. a Canon PIXMA/G-series with WiFi: POST application/ipp to
 * {@code http://<printer-ip>:631/ipp/print}. Canon WiFi models that support
 * AirPrint / Mopria almost always accept IPP Print-Job with a PDF (check
 * {@link #getPrinterAttributes} -&gt; {@code supportsPdf} first; some accept
 * only image/jpeg or PWG raster, in which case send JPEG via
 * {@link #printJpeg} or fall back to the Android print screen).
 *
 * <pre>
 *   IppPrint.PrinterInfo info = IppPrint.getPrinterAttributes("192.168.1.50");
 *   if (info.ok &amp;&amp; info.supportsPdf) {
 *       IppPrint.Options o = new IppPrint.Options();
 *       o.copies = 2; o.color = false; o.media = IppPrint.MEDIA_A4; o.jobName = "Order #123";
 *       IppPrint.Result r = IppPrint.printPdf("192.168.1.50", pdfBytes, o);
 *       if (!r.ok) show(r.error);            // honest, human-readable reason
 *   }
 *   // or discover printers on the shop WiFi:
 *   IppPrint.Discovery d = IppPrint.discover(context, 8000, callback);
 * </pre>
 *
 * <h3>Design notes / limits</h3>
 * <ul>
 *   <li>Sync methods do network I/O: <b>never call on the UI thread</b>
 *       (NetworkOnMainThreadException). Use the {@code *Async} variants or
 *       your own background thread.</li>
 *   <li>Transport is a raw socket speaking HTTP/1.1, not HttpURLConnection,
 *       so it works even though the app manifest sets
 *       {@code usesCleartextTraffic="false"} (that policy gates
 *       HttpURLConnection, not plain LAN sockets) and no manifest edit is
 *       needed for printing. INTERNET permission (already declared) is
 *       enough. For mDNS discovery some phones also want
 *       {@code CHANGE_WIFI_MULTICAST_STATE} in the manifest — add it if
 *       discovery finds nothing on a particular handset.</li>
 *   <li>Plain IPP only: no IPPS/TLS ({@code ipps://}, port 443/631-SSL), no
 *       Digest authentication. If the printer demands either, the error
 *       string says so; turn off "IPP authentication / force SSL" in the
 *       printer's web settings, or use the Canon PRINT app. Basic auth is
 *       supported via {@link Options#username}/{@link Options#password}.</li>
 *   <li>IPP 1.1 is sent, with one automatic retry as IPP 1.0 if the printer
 *       answers version-not-supported. HTTP redirects (301/307/308) to
 *       another path on the same printer are followed (max 3).</li>
 *   <li>Unsupported job values (media/colour/copies the printer cannot do)
 *       are normally substituted by the printer, not rejected
 *       (ipp-attribute-fidelity is not set). "ok" means the printer accepted
 *       the job, not that paper came out — check printer-state / job state
 *       via Get-Printer-Attributes if that matters, and keep the manual
 *       "Mark Printed" step.</li>
 *   <li>The whole document is held in memory as {@code byte[]} (fine for
 *       shop PDFs/JPEG sheets; not for 100&nbsp;MB scans).</li>
 *   <li>Discovery uses NsdManager {@code _ipp._tcp} only (not
 *       {@code _ipps._tcp}, since TLS printing is unsupported). The TXT
 *       record {@code rp} gives the real resource path; {@code pdl} lists
 *       document formats. Callbacks arrive on a binder/background thread —
 *       post to the UI thread yourself.</li>
 * </ul>
 */
public final class IppPrint {

    private IppPrint() { }

    public static final int DEFAULT_PORT = 631;
    public static final String DEFAULT_PATH = "/ipp/print";
    public static final String FORMAT_PDF = "application/pdf";
    public static final String FORMAT_JPEG = "image/jpeg";
    public static final String FORMAT_PNG = "image/png";
    public static final String MEDIA_A4 = "iso_a4_210x297mm";
    public static final String MEDIA_A5 = "iso_a5_148x210mm";
    public static final String MEDIA_LETTER = "na_letter_8.5x11in";
    public static final String MEDIA_4X6 = "na_index-4x6_4x6in";   // PWG name for 4x6 photo paper

    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final AtomicInteger REQUEST_ID = new AtomicInteger(1);

    // IPP operation ids (RFC 8011)
    private static final int OP_PRINT_JOB = 0x0002;
    private static final int OP_GET_PRINTER_ATTRIBUTES = 0x000B;
    // Attribute group tags
    private static final int GROUP_OPERATION = 0x01, GROUP_JOB = 0x02, GROUP_END = 0x03;
    // Value tags
    private static final int TAG_INTEGER = 0x21, TAG_BOOLEAN = 0x22, TAG_ENUM = 0x23,
            TAG_TEXT = 0x41, TAG_NAME = 0x42, TAG_KEYWORD = 0x44, TAG_URI = 0x45,
            TAG_CHARSET = 0x47, TAG_LANGUAGE = 0x48, TAG_MIME = 0x49;

    // ------------------------------------------------------------------ options / results
    /** Print options; public fields, sensible defaults, mutate before the call. */
    public static final class Options {
        public int copies = 1;                       // clamped 1..100
        public boolean color = true;                 // false = monochrome
        public String media = MEDIA_A4;              // PWG media name, null = printer default
        public String jobName = "Android Agent";      // shown on printer display / job list
        public String userName = "Android Agent";
        public String sides = null;                  // null | "one-sided" | "two-sided-long-edge" | "two-sided-short-edge"
        public int quality = 0;                      // 0 = default, 3 draft, 4 normal, 5 high
        public boolean landscape = false;            // orientation-requested 4 vs 3
        public int connectTimeoutMs = 5000;
        public int readTimeoutMs = 60000;            // big PDFs on slow printers need this
        public String username = null;               // Basic auth only (see class doc)
        public String password = null;
    }

    /** Outcome of a print or attribute request. {@code error} is set iff {@code !ok}. */
    public static final class Result {
        public boolean ok;
        public int httpCode;                         // 0 if no HTTP response was received
        public int ippStatus = -1;                   // RFC 8011 status-code, -1 if none parsed
        public String statusText = "";
        public int jobId = -1;
        public String jobUri = null;
        public String error = null;
        /** All response attributes, name -&gt; values as readable strings (1setOf preserved). */
        public final Map<String, List<String>> attributes = new LinkedHashMap<String, List<String>>();

        public String firstAttr(String name) {
            List<String> v = attributes.get(name);
            return (v == null || v.isEmpty()) ? null : v.get(0);
        }
        public List<String> attrList(String name) {
            List<String> v = attributes.get(name);
            return v == null ? new ArrayList<String>() : v;
        }
        static Result fail(String error) {
            Result r = new Result();
            r.ok = false;
            r.error = error;
            return r;
        }
        @Override public String toString() {
            return ok ? "OK jobId=" + jobId + " " + statusText
                      : "FAIL http=" + httpCode + " ipp=" + ippStatus + " " + error;
        }
    }

    /** Parsed Get-Printer-Attributes: use it to test a printer before trusting it with orders. */
    public static final class PrinterInfo {
        public boolean ok;
        public String error = null;
        public String host, path;
        public int port;
        public String makeModel = null, printerName = null;
        public int state = -1;                       // 3 idle, 4 processing, 5 stopped
        public String stateText = "";
        public List<String> stateReasons = new ArrayList<String>();
        public List<String> formats = new ArrayList<String>();       // document-format-supported
        public List<String> media = new ArrayList<String>();         // media-supported
        public List<String> colorModes = new ArrayList<String>();    // print-color-mode-supported
        public List<String> sides = new ArrayList<String>();         // sides-supported
        public int copiesMax = -1;
        public boolean supportsPdf, supportsJpeg;
        public Result raw;                           // full attribute map, for anything else
        @Override public String toString() {
            return ok ? makeModel + " [" + stateText + "] formats=" + formats
                      : "FAIL " + error;
        }
    }

    public interface Callback { void onResult(Result result); }
    public interface InfoCallback { void onResult(PrinterInfo info); }

    // ------------------------------------------------------------------ target parsing (pure)
    /**
     * Accept "192.168.1.50", "192.168.1.50:631", "printer.local",
     * "http://192.168.1.50:631/ipp/print", "ipp://host/ipp/print2" etc.
     * Returns {host, port, path}. Pure function (JVM-testable).
     */
    public static String[] parseTarget(String target) {
        String t = target == null ? "" : target.trim();
        String path = DEFAULT_PATH;
        int port = DEFAULT_PORT;
        int scheme = t.indexOf("://");
        if (scheme >= 0) t = t.substring(scheme + 3);
        int slash = t.indexOf('/');
        if (slash >= 0) {
            path = t.substring(slash);
            t = t.substring(0, slash);
            if (path.length() == 0) path = DEFAULT_PATH;
        }
        int colon = t.lastIndexOf(':');
        if (colon > 0 && t.indexOf(':') == colon) {          // host:port (not a bare IPv6 literal)
            try {
                port = Integer.parseInt(t.substring(colon + 1));
                t = t.substring(0, colon);
            } catch (NumberFormatException ignored) { }
        }
        return new String[]{t, String.valueOf(port), path};
    }

    private static String printerUri(String[] hp) {
        return "ipp://" + hp[0] + ":" + hp[1] + hp[2];
    }

    // ------------------------------------------------------------------ public API: print
    /** Print a PDF. {@code target} is an IP/host[:port][/path] — see {@link #parseTarget}. */
    public static Result printPdf(String target, byte[] pdf, Options options) {
        return print(target, pdf, FORMAT_PDF, options);
    }

    /** Print a JPEG (passport/photo sheet). Check {@code supportsJpeg} first if unsure. */
    public static Result printJpeg(String target, byte[] jpeg, Options options) {
        return print(target, jpeg, FORMAT_JPEG, options);
    }

    /** Print any document format the printer claims to support (e.g. image/png, application/octet-stream). */
    public static Result print(String target, byte[] document, String documentFormat, Options options) {
        Options o = options == null ? new Options() : options;
        if (document == null || document.length == 0) return Result.fail("Nothing to print: document is empty.");
        String[] hp = parseTarget(target);
        if (hp[0].length() == 0) return Result.fail("No printer address set. Enter the printer IP (e.g. 192.168.1.50).");
        byte[] body = encodePrintJob(printerUri(hp), documentFormat, o, document, 1, 1);
        Result r = exchange(hp, body, o);
        if (!r.ok && r.ippStatus == 0x0503) {                 // version-not-supported: retry as IPP 1.0
            r = exchange(hp, encodePrintJob(printerUri(hp), documentFormat, o, document, 1, 0), o);
        }
        return r;
    }

    public static void printPdfAsync(final String target, final byte[] pdf,
                                     final Options options, final Callback callback) {
        new Thread(new Runnable() {
            @Override public void run() { callback.onResult(printPdf(target, pdf, options)); }
        }, "ipp-print").start();
    }

    // ------------------------------------------------------------------ public API: printer attributes
    /** Ask the printer what it is and what it accepts. Also the "test connection" call. */
    public static PrinterInfo getPrinterAttributes(String target) {
        return getPrinterAttributes(target, null);
    }

    public static PrinterInfo getPrinterAttributes(String target, Options options) {
        Options o = options == null ? new Options() : options;
        if (options == null) o.readTimeoutMs = 15000;
        String[] hp = parseTarget(target);
        PrinterInfo info = new PrinterInfo();
        info.host = hp[0];
        info.port = Integer.parseInt(hp[1]);
        info.path = hp[2];
        if (hp[0].length() == 0) {
            info.ok = false;
            info.error = "No printer address set. Enter the printer IP (e.g. 192.168.1.50).";
            return info;
        }
        Result r = exchange(hp, encodeGetPrinterAttributes(printerUri(hp), o, 1, 1), o);
        if (!r.ok && r.ippStatus == 0x0503) {
            r = exchange(hp, encodeGetPrinterAttributes(printerUri(hp), o, 1, 0), o);
        }
        info.raw = r;
        info.ok = r.ok;
        info.error = r.error;
        if (r.ok) {
            info.makeModel = r.firstAttr("printer-make-and-model");
            info.printerName = r.firstAttr("printer-name");
            info.stateReasons = r.attrList("printer-state-reasons");
            info.formats = r.attrList("document-format-supported");
            info.media = r.attrList("media-supported");
            info.colorModes = r.attrList("print-color-mode-supported");
            info.sides = r.attrList("sides-supported");
            String st = r.firstAttr("printer-state");
            if (st != null) {
                try { info.state = Integer.parseInt(st); } catch (NumberFormatException ignored) { }
            }
            info.stateText = info.state == 3 ? "idle" : info.state == 4 ? "printing"
                    : info.state == 5 ? "stopped (check paper/ink/cover)" : "unknown";
            String copies = r.firstAttr("copies-supported");
            if (copies != null && copies.contains("-")) {
                try { info.copiesMax = Integer.parseInt(copies.substring(copies.indexOf('-') + 1).trim()); }
                catch (NumberFormatException ignored) { }
            }
            for (String f : info.formats) {
                if (FORMAT_PDF.equalsIgnoreCase(f)) info.supportsPdf = true;
                if (FORMAT_JPEG.equalsIgnoreCase(f)) info.supportsJpeg = true;
            }
        }
        return info;
    }

    public static void getPrinterAttributesAsync(final String target, final InfoCallback callback) {
        new Thread(new Runnable() {
            @Override public void run() { callback.onResult(getPrinterAttributes(target)); }
        }, "ipp-attrs").start();
    }

    // ------------------------------------------------------------------ IPP encoding (pure)
    /** Encode a Print-Job request (header + attributes + document bytes). Pure function. */
    public static byte[] encodePrintJob(String printerUri, String documentFormat,
                                        Options o, byte[] document) {
        return encodePrintJob(printerUri, documentFormat, o, document, 1, 1);
    }

    static byte[] encodePrintJob(String printerUri, String documentFormat,
                                 Options o, byte[] document, int verMajor, int verMinor) {
        if (o == null) o = new Options();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        writeHeader(b, OP_PRINT_JOB, verMajor, verMinor);
        b.write(GROUP_OPERATION);
        attrString(b, TAG_CHARSET, "attributes-charset", "utf-8");
        attrString(b, TAG_LANGUAGE, "attributes-natural-language", "en");
        attrString(b, TAG_URI, "printer-uri", printerUri);
        attrString(b, TAG_NAME, "requesting-user-name", safe(o.userName, "Android Agent"));
        attrString(b, TAG_NAME, "job-name", safe(o.jobName, "Android Agent"));
        attrString(b, TAG_MIME, "document-format",
                documentFormat == null ? FORMAT_PDF : documentFormat);
        b.write(GROUP_JOB);
        attrInt(b, TAG_INTEGER, "copies", Math.max(1, Math.min(100, o.copies)));
        attrString(b, TAG_KEYWORD, "print-color-mode", o.color ? "color" : "monochrome");
        if (o.media != null && o.media.length() > 0) attrString(b, TAG_KEYWORD, "media", o.media);
        if (o.sides != null && o.sides.length() > 0) attrString(b, TAG_KEYWORD, "sides", o.sides);
        if (o.quality >= 3 && o.quality <= 5) attrInt(b, TAG_ENUM, "print-quality", o.quality);
        attrInt(b, TAG_ENUM, "orientation-requested", o.landscape ? 4 : 3);
        b.write(GROUP_END);
        if (document != null) b.write(document, 0, document.length);
        return b.toByteArray();
    }

    /** Encode a Get-Printer-Attributes request asking for the attributes this app uses. Pure function. */
    public static byte[] encodeGetPrinterAttributes(String printerUri, Options o) {
        return encodeGetPrinterAttributes(printerUri, o, 1, 1);
    }

    static byte[] encodeGetPrinterAttributes(String printerUri, Options o, int verMajor, int verMinor) {
        if (o == null) o = new Options();
        String[] wanted = {"printer-name", "printer-make-and-model", "printer-state",
                "printer-state-reasons", "document-format-supported", "media-supported",
                "media-default", "print-color-mode-supported", "sides-supported",
                "copies-supported", "printer-is-accepting-jobs", "queued-job-count",
                "uri-supported", "ipp-versions-supported"};
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        writeHeader(b, OP_GET_PRINTER_ATTRIBUTES, verMajor, verMinor);
        b.write(GROUP_OPERATION);
        attrString(b, TAG_CHARSET, "attributes-charset", "utf-8");
        attrString(b, TAG_LANGUAGE, "attributes-natural-language", "en");
        attrString(b, TAG_URI, "printer-uri", printerUri);
        attrString(b, TAG_NAME, "requesting-user-name", safe(o.userName, "Android Agent"));
        for (int i = 0; i < wanted.length; i++) {
            // 1setOf keyword: first value carries the name, the rest have empty names
            attrString(b, TAG_KEYWORD, i == 0 ? "requested-attributes" : "", wanted[i]);
        }
        b.write(GROUP_END);
        return b.toByteArray();
    }

    private static String safe(String v, String fallback) {
        return (v == null || v.trim().length() == 0) ? fallback : v.trim();
    }

    private static void writeHeader(ByteArrayOutputStream b, int op, int verMajor, int verMinor) {
        b.write(verMajor); b.write(verMinor);
        writeShort(b, op);
        writeInt(b, REQUEST_ID.getAndIncrement());
    }

    private static void writeShort(ByteArrayOutputStream b, int v) {
        b.write((v >> 8) & 0xFF); b.write(v & 0xFF);
    }

    private static void writeInt(ByteArrayOutputStream b, int v) {
        b.write((v >> 24) & 0xFF); b.write((v >> 16) & 0xFF);
        b.write((v >> 8) & 0xFF); b.write(v & 0xFF);
    }

    private static void attrString(ByteArrayOutputStream b, int tag, String name, String value) {
        byte[] n = name.getBytes(UTF8), v = value.getBytes(UTF8);
        b.write(tag);
        writeShort(b, n.length); b.write(n, 0, n.length);
        writeShort(b, v.length); b.write(v, 0, v.length);
    }

    private static void attrInt(ByteArrayOutputStream b, int tag, String name, int value) {
        byte[] n = name.getBytes(UTF8);
        b.write(tag);
        writeShort(b, n.length); b.write(n, 0, n.length);
        writeShort(b, 4); writeInt(b, value);
    }

    // ------------------------------------------------------------------ IPP response parsing (pure)
    /** Human text for an RFC 8011 status-code. Pure function. */
    public static String statusText(int code) {
        switch (code) {
            case 0x0000: return "successful-ok";
            case 0x0001: return "successful-ok (some attributes ignored/substituted)";
            case 0x0002: return "successful-ok (conflicting attributes)";
            case 0x0400: return "client-error-bad-request";
            case 0x0401: return "client-error-forbidden";
            case 0x0402: return "client-error-not-authenticated (printer wants a login)";
            case 0x0403: return "client-error-not-authorized";
            case 0x0404: return "client-error-not-possible";
            case 0x0405: return "client-error-timeout";
            case 0x0406: return "client-error-not-found (wrong printer path?)";
            case 0x0407: return "client-error-gone";
            case 0x0408: return "client-error-request-entity-too-large (file too big for printer)";
            case 0x0409: return "client-error-attributes-or-values-not-supported";
            case 0x040A: return "client-error-document-format-not-supported (printer cannot take this file type - check document-format-supported)";
            case 0x040B: return "client-error-document-format-error (file is damaged or not really that format)";
            case 0x040C: return "client-error-document-access-error";
            case 0x0500: return "server-error-internal-error (printer fault - restart printer)";
            case 0x0501: return "server-error-operation-not-supported";
            case 0x0502: return "server-error-service-unavailable";
            case 0x0503: return "server-error-version-not-supported";
            case 0x0504: return "server-error-device-error (check paper/ink/cover)";
            case 0x0505: return "server-error-temporary-error (try again)";
            case 0x0506: return "server-error-not-accepting-jobs (printer paused/offline)";
            case 0x0507: return "server-error-busy (printer busy - try again)";
            case 0x0508: return "server-error-job-canceled";
            case 0x050B: return "server-error-too-many-jobs";
            default: return "ipp-status-0x" + Integer.toHexString(code);
        }
    }

    /**
     * Parse an IPP response body. Values are rendered readably: integers/enums
     * as decimal, booleans true/false, ranges "1-99", resolutions "300x300dpi",
     * strings as UTF-8. Pure function (JVM-testable).
     */
    public static Result parseResponse(byte[] body, int httpCode) {
        Result r = new Result();
        r.httpCode = httpCode;
        if (body == null || body.length < 8) {
            r.ok = false;
            r.error = "Printer sent an empty/short reply (HTTP " + httpCode + "). "
                    + "It may not support IPP printing on this path.";
            return r;
        }
        int[] pos = {0};
        pos[0] += 2;                                          // version
        r.ippStatus = readShort(body, pos);
        pos[0] += 4;                                          // request-id
        r.statusText = statusText(r.ippStatus);
        String currentName = null;
        while (pos[0] < body.length) {
            int tag = body[pos[0]++] & 0xFF;
            if (tag == GROUP_END) break;
            if (tag >= 0x01 && tag <= 0x0F) { currentName = null; continue; }   // group delimiter
            if (pos[0] + 2 > body.length) break;
            int nameLen = readShort(body, pos);
            if (pos[0] + nameLen + 2 > body.length) break;
            String name = nameLen > 0 ? new String(body, pos[0], nameLen, UTF8) : currentName;
            pos[0] += nameLen;
            int valueLen = readShort(body, pos);
            if (pos[0] + valueLen > body.length) break;
            String value = renderValue(tag, body, pos[0], valueLen);
            pos[0] += valueLen;
            if (name != null) {
                currentName = name;
                List<String> list = r.attributes.get(name);
                if (list == null) { list = new ArrayList<String>(); r.attributes.put(name, list); }
                list.add(value);
            }
        }
        String jobId = r.firstAttr("job-id");
        if (jobId != null) {
            try { r.jobId = Integer.parseInt(jobId); } catch (NumberFormatException ignored) { }
        }
        r.jobUri = r.firstAttr("job-uri");
        r.ok = r.ippStatus >= 0x0000 && r.ippStatus <= 0x00FF;   // successful-* class
        if (!r.ok) r.error = "Printer refused the job: " + r.statusText + ".";
        return r;
    }

    private static int readShort(byte[] b, int[] pos) {
        int v = ((b[pos[0]] & 0xFF) << 8) | (b[pos[0] + 1] & 0xFF);
        pos[0] += 2;
        return v;
    }

    private static int readInt(byte[] b, int off) {
        return ((b[off] & 0xFF) << 24) | ((b[off + 1] & 0xFF) << 16)
                | ((b[off + 2] & 0xFF) << 8) | (b[off + 3] & 0xFF);
    }

    private static String renderValue(int tag, byte[] b, int off, int len) {
        try {
            switch (tag) {
                case TAG_INTEGER: case TAG_ENUM:
                    return len == 4 ? String.valueOf(readInt(b, off)) : "";
                case TAG_BOOLEAN:
                    return len >= 1 && b[off] != 0 ? "true" : "false";
                case 0x33:   // rangeOfInteger
                    return len == 8 ? readInt(b, off) + "-" + readInt(b, off + 4) : "";
                case 0x32:   // resolution: x, y, units (3=dpi, 4=dpcm)
                    return len == 9 ? readInt(b, off) + "x" + readInt(b, off + 4)
                            + (b[off + 8] == 4 ? "dpcm" : "dpi") : "";
                case 0x13:   // no-value
                case 0x12:   // unknown
                case 0x15:   // not-settable
                case 0x16:   // delete-attribute
                case 0x17:   // admin-define
                    return "";
                default:     // text/name/keyword/uri/charset/language/mime and anything else: UTF-8
                    return new String(b, off, len, UTF8);
            }
        } catch (Exception e) {
            return "";
        }
    }

    // ------------------------------------------------------------------ HTTP transport over raw socket
    private static Result exchange(String[] hp, byte[] ippBody, Options o) {
        String host = hp[0], path = hp[2];
        int port = Integer.parseInt(hp[1]);
        for (int redirect = 0; redirect <= 3; redirect++) {
            HttpReply reply;
            try {
                reply = httpPost(host, port, path, ippBody, o);
            } catch (UnknownHostException e) {
                return Result.fail("Printer address not found: " + host
                        + ". Check the IP and that the phone is on the shop WiFi.");
            } catch (ConnectException e) {
                return Result.fail("Cannot connect to printer " + host + ":" + port
                        + " (" + e.getMessage() + "). Is the printer on, on the same WiFi, "
                        + "and is IPP/AirPrint enabled in its settings?");
            } catch (SocketTimeoutException e) {
                return Result.fail("Printer " + host + ":" + port + " did not answer in time. "
                        + "Check it is on and not busy/error, then try again.");
            } catch (IOException e) {
                return Result.fail("Talking to printer " + host + ":" + port + " failed: "
                        + e.getMessage());
            }
            if ((reply.code == 301 || reply.code == 307 || reply.code == 308)
                    && reply.location != null) {
                String loc = reply.location.trim();
                int scheme = loc.indexOf("://");
                if (scheme >= 0) {
                    String[] next = parseTarget(loc);
                    if (!next[0].equalsIgnoreCase(host)) {
                        return Result.fail("Printer redirected to another host (" + loc
                                + ") - not followed for safety.");
                    }
                    path = next[2];
                    port = Integer.parseInt(next[1]);
                } else {
                    path = loc.startsWith("/") ? loc : "/" + loc;
                }
                continue;
            }
            if (reply.code == 401 || reply.code == 403) {
                return Result.fail("Printer asks for a login (HTTP " + reply.code
                        + "). Turn off IPP authentication in the printer's web settings, "
                        + "or set username/password (Basic auth only; Digest is not supported).");
            }
            if (reply.code == 404) {
                return Result.fail("Printer has no IPP service at " + path + " (HTTP 404). "
                        + "Try " + DEFAULT_PATH + ", or use printer discovery to get the right path (rp).");
            }
            if (reply.code == 426) {
                return Result.fail("Printer demands encrypted IPP (IPPS/TLS, HTTP 426), which this "
                        + "app does not support. Turn off 'force SSL' in the printer settings if possible.");
            }
            if (reply.code != 200) {
                return Result.fail("Printer answered HTTP " + reply.code + " instead of an IPP reply.");
            }
            return parseResponse(reply.body, reply.code);
        }
        return Result.fail("Printer kept redirecting - giving up.");
    }

    private static final class HttpReply {
        int code; String location; byte[] body;
    }

    private static HttpReply httpPost(String host, int port, String path,
                                      byte[] body, Options o) throws IOException {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port), Math.max(1000, o.connectTimeoutMs));
            socket.setSoTimeout(Math.max(1000, o.readTimeoutMs));
            OutputStream out = socket.getOutputStream();
            StringBuilder head = new StringBuilder();
            head.append("POST ").append(path).append(" HTTP/1.1\r\n");
            head.append("Host: ").append(host).append(':').append(port).append("\r\n");
            head.append("Content-Type: application/ipp\r\n");
            head.append("Content-Length: ").append(body.length).append("\r\n");
            head.append("Connection: close\r\n");
            if (o.username != null && o.username.length() > 0) {
                String cred = o.username + ":" + (o.password == null ? "" : o.password);
                head.append("Authorization: Basic ")
                        .append(Base64.getEncoder().encodeToString(cred.getBytes(UTF8)))
                        .append("\r\n");
            }
            head.append("\r\n");
            out.write(head.toString().getBytes(UTF8));
            try {
                out.write(body);
                out.flush();
            } catch (IOException writeFailed) {
                // Printer may have rejected early and closed; still try to read its reply.
            }
            InputStream in = new BufferedInputStream(socket.getInputStream());
            HttpReply reply = new HttpReply();
            Map<String, String> headers;
            do {   // skip interim 100 Continue
                headers = readHeaders(in, reply);
            } while (reply.code == 100);
            reply.location = headers.get("location");
            reply.body = readBody(in, headers);
            return reply;
        } finally {
            try { socket.close(); } catch (IOException ignored) { }
        }
    }

    private static Map<String, String> readHeaders(InputStream in, HttpReply reply) throws IOException {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        int matched = 0;   // progress matching "\r\n\r\n"
        int[] end = {'\r', '\n', '\r', '\n'};
        int c;
        while ((c = in.read()) != -1) {
            raw.write(c);
            if (raw.size() > 65536) throw new IOException("printer sent oversized HTTP headers");
            matched = (c == end[matched]) ? matched + 1 : (c == '\r' ? 1 : 0);
            if (matched == 4) break;
        }
        if (raw.size() == 0) throw new IOException("printer closed the connection without replying");
        String text = new String(raw.toByteArray(), UTF8);
        String[] lines = text.split("\r\n");
        reply.code = 0;
        if (lines.length > 0) {
            String[] parts = lines[0].split(" ");
            if (parts.length >= 2) {
                try { reply.code = Integer.parseInt(parts[1]); } catch (NumberFormatException ignored) { }
            }
        }
        Map<String, String> headers = new HashMap<String, String>();
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            if (colon > 0) {
                headers.put(lines[i].substring(0, colon).trim().toLowerCase(),
                        lines[i].substring(colon + 1).trim());
            }
        }
        return headers;
    }

    private static byte[] readBody(InputStream in, Map<String, String> headers) throws IOException {
        final int cap = 8 * 1024 * 1024;
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        String te = headers.get("transfer-encoding");
        if (te != null && te.toLowerCase().contains("chunked")) {
            while (true) {
                String sizeLine = readLine(in);
                if (sizeLine == null) break;
                int semi = sizeLine.indexOf(';');
                if (semi >= 0) sizeLine = sizeLine.substring(0, semi);
                int size;
                try { size = Integer.parseInt(sizeLine.trim(), 16); }
                catch (NumberFormatException e) { break; }
                if (size <= 0) {   // last chunk: swallow trailers up to blank line
                    String line;
                    while ((line = readLine(in)) != null && line.length() > 0) { }
                    break;
                }
                copyN(in, body, size, cap);
                readLine(in);      // CRLF after chunk
            }
            return body.toByteArray();
        }
        String cl = headers.get("content-length");
        if (cl != null) {
            try {
                copyN(in, body, Math.min(cap, Integer.parseInt(cl.trim())), cap);
                return body.toByteArray();
            } catch (NumberFormatException ignored) { }
        }
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1 && body.size() < cap) {
            body.write(buf, 0, Math.min(n, cap - body.size()));
        }
        return body.toByteArray();
    }

    private static void copyN(InputStream in, ByteArrayOutputStream out, int count, int cap)
            throws IOException {
        byte[] buf = new byte[8192];
        int left = count;
        while (left > 0) {
            int n = in.read(buf, 0, Math.min(buf.length, left));
            if (n == -1) break;
            if (out.size() < cap) out.write(buf, 0, Math.min(n, cap - out.size()));
            left -= n;
        }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int c;
        boolean any = false;
        while ((c = in.read()) != -1) {
            any = true;
            if (c == '\n') break;
            if (c != '\r') line.write(c);
            if (line.size() > 8192) break;
        }
        return any ? new String(line.toByteArray(), UTF8) : null;
    }

    // ------------------------------------------------------------------ mDNS discovery (_ipp._tcp)
    /** A printer found on the local WiFi. {@code target()} feeds straight into print/getPrinterAttributes. */
    public static final class DiscoveredPrinter {
        public String name;                          // service name, e.g. "Canon G3010 series"
        public String host;                          // IP or hostname
        public int port = DEFAULT_PORT;
        public String path = DEFAULT_PATH;           // from TXT rp=, e.g. /ipp/print
        public String model = null;                  // TXT ty=
        public List<String> formats = new ArrayList<String>();   // TXT pdl=
        public Map<String, String> txt = new LinkedHashMap<String, String>();
        public String target() { return host + ":" + port + path; }
        @Override public String toString() {
            return name + " @ " + target() + (model == null ? "" : " (" + model + ")");
        }
    }

    public interface DiscoveryCallback {
        void onFound(DiscoveredPrinter printer);     // may be called several times, background thread
        void onError(String error);
        void onFinished();                           // timeout reached or stop() called
    }

    /** Handle for a running discovery; call {@link #stop()} when done (idempotent). */
    public static final class Discovery {
        private NsdManager manager;
        private NsdManager.DiscoveryListener listener;
        private volatile boolean stopped;
        private DiscoveryCallback callback;

        public void stop() {
            if (stopped) return;
            stopped = true;
            try { if (manager != null && listener != null) manager.stopServiceDiscovery(listener); }
            catch (Exception ignored) { }
            if (callback != null) callback.onFinished();
        }
        public boolean isStopped() { return stopped; }
    }

    /**
     * Discover IPP printers on the local WiFi via mDNS/DNS-SD ({@code _ipp._tcp}).
     * Runs until {@code timeoutMs} elapses or {@link Discovery#stop()} is called.
     * Resolves are serialised (older Android allows only one resolve at a time).
     */
    public static Discovery discover(Context context, final int timeoutMs,
                                     final DiscoveryCallback callback) {
        final Discovery discovery = new Discovery();
        discovery.callback = callback;
        final NsdManager manager = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
        if (manager == null) {
            callback.onError("This phone does not provide network service discovery (NSD). "
                    + "Enter the printer IP manually.");
            callback.onFinished();
            discovery.stopped = true;
            return discovery;
        }
        discovery.manager = manager;
        final ArrayDeque<NsdServiceInfo> resolveQueue = new ArrayDeque<NsdServiceInfo>();
        final Set<String> seen = new HashSet<String>();
        final boolean[] resolving = {false};

        final NsdManager.ResolveListener resolveListener = new NsdManager.ResolveListener() {
            @Override public void onResolveFailed(NsdServiceInfo info, int errorCode) {
                nextResolve();
            }
            @Override public void onServiceResolved(NsdServiceInfo info) {
                try {
                    DiscoveredPrinter p = new DiscoveredPrinter();
                    p.name = info.getServiceName();
                    p.port = info.getPort() > 0 ? info.getPort() : DEFAULT_PORT;
                    InetAddress addr = null;
                    if (Build.VERSION.SDK_INT >= 34) {
                        List<InetAddress> addrs = info.getHostAddresses();
                        if (addrs != null && !addrs.isEmpty()) addr = addrs.get(0);
                    }
                    if (addr == null) addr = info.getHost();
                    if (addr == null) return;
                    p.host = addr.getHostAddress();
                    Map<String, byte[]> attrs = info.getAttributes();
                    if (attrs != null) {
                        for (Map.Entry<String, byte[]> e : attrs.entrySet()) {
                            String v = e.getValue() == null ? "" : new String(e.getValue(), UTF8);
                            p.txt.put(e.getKey(), v);
                        }
                    }
                    String rp = p.txt.get("rp");
                    if (rp != null && rp.trim().length() > 0) {
                        p.path = rp.startsWith("/") ? rp.trim() : "/" + rp.trim();
                    }
                    p.model = p.txt.get("ty");
                    String pdl = p.txt.get("pdl");
                    if (pdl != null) p.formats = Arrays.asList(pdl.split(","));
                    synchronized (seen) {
                        if (!seen.add(p.target())) return;   // same printer announced twice
                    }
                    if (!discovery.stopped) callback.onFound(p);
                } finally {
                    nextResolve();
                }
            }
            private void nextResolve() {
                NsdServiceInfo next;
                synchronized (resolveQueue) {
                    next = resolveQueue.poll();
                    if (next == null) { resolving[0] = false; return; }
                }
                try { manager.resolveService(next, this); }
                catch (Exception e) { nextResolve(); }
            }
        };

        discovery.listener = new NsdManager.DiscoveryListener() {
            @Override public void onDiscoveryStarted(String serviceType) { }
            @Override public void onServiceFound(NsdServiceInfo info) {
                if (discovery.stopped) return;
                synchronized (resolveQueue) {
                    if (resolving[0]) { resolveQueue.add(info); return; }
                    resolving[0] = true;
                }
                try { manager.resolveService(info, resolveListener); }
                catch (Exception e) {
                    synchronized (resolveQueue) { resolving[0] = false; }
                }
            }
            @Override public void onServiceLost(NsdServiceInfo info) { }
            @Override public void onDiscoveryStopped(String serviceType) { }
            @Override public void onStartDiscoveryFailed(String serviceType, int errorCode) {
                if (!discovery.stopped) {
                    callback.onError("Printer discovery could not start (error " + errorCode
                            + "). Check WiFi is on, or enter the printer IP manually.");
                }
                discovery.stop();
            }
            @Override public void onStopDiscoveryFailed(String serviceType, int errorCode) { }
        };

        try {
            manager.discoverServices("_ipp._tcp", NsdManager.PROTOCOL_DNS_SD, discovery.listener);
        } catch (Exception e) {
            callback.onError("Printer discovery failed: " + e.getMessage()
                    + ". Enter the printer IP manually.");
            discovery.stop();
            return discovery;
        }
        if (timeoutMs > 0) {
            Thread timer = new Thread(new Runnable() {
                @Override public void run() {
                    try { Thread.sleep(timeoutMs); } catch (InterruptedException ignored) { }
                    discovery.stop();
                }
            }, "ipp-discovery-timeout");
            timer.setDaemon(true);
            timer.start();
        }
        return discovery;
    }
}
