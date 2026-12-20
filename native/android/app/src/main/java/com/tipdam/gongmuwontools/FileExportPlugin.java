package com.tipdam.gongmuwontools;

import android.Manifest;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.RectF;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.util.Base64;

import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Android 네이티브 파일 저장·공유·인쇄 브리지 (v1.4).
 *
 * Capacitor Android WebView에서는 웹용 &lt;a download="blob:..."&gt;, navigator.share({ files }),
 * window.print()가 동작하지 않으므로, PDF·PNG 내보내기를 네이티브로 처리한다.
 *
 * JS 호출 예:
 *   Capacitor.Plugins.FileExport.saveFile({ dataUrl, filename, mimeType })  → { ok, displayName, uri }
 *   Capacitor.Plugins.FileExport.shareFile({ dataUrl, filename, mimeType, title }) → { ok, uri }
 *   Capacitor.Plugins.FileExport.printPdf({ dataUrl, title }) → { ok }  (다페이지 PDF 시스템 인쇄 시트)
 *   Capacitor.Plugins.FileExport.printImage({ dataUrl, title }) → { ok }
 *
 * - saveFile: API 29+는 MediaStore.Downloads(PDF 등) / MediaStore.Images.Media(PNG·JPG,
 *   Pictures/공무원실무도구함)에 저장. API 28 이하는 Environment.getExternalStoragePublicDirectory(DIRECTORY_DOWNLOADS).
 * - shareFile: cacheDir/shared_exports/에 임시 파일을 쓰고 FileProvider URI로 ACTION_SEND chooser 실행.
 * - printPdf: PrintManager + 커스텀 PrintDocumentAdapter로 PDF 바이트를 그대로 시스템 인쇄 스풀러에 넘김(다페이지 지원).
 */
@CapacitorPlugin(
        name = "FileExport",
        permissions = {
                @Permission(alias = "storage", strings = { Manifest.permission.WRITE_EXTERNAL_STORAGE })
        }
)
public class FileExportPlugin extends Plugin {

    private static final String SHARE_DIR = "shared_exports";
    private static final String ALBUM_DIR = "공무원실무도구함";
    private static final String PERMISSION_STORAGE = "storage";

    private static class PendingFile {
        final PluginCall call;
        final byte[] bytes;
        final String filename;
        final String mimeType;

        PendingFile(PluginCall call, byte[] bytes, String filename, String mimeType) {
            this.call = call;
            this.bytes = bytes;
            this.filename = filename;
            this.mimeType = mimeType;
        }
    }

    private PendingFile pendingSave;

    /* ---------------- saveFile ---------------- */

    @PluginMethod
    public void saveFile(final PluginCall call) {
        final byte[] bytes = decodePayload(call);
        if (bytes == null) {
            call.reject("저장할 파일 데이터(dataUrl 또는 base64)가 없습니다");
            return;
        }
        final String mimeType = normalizeMime(call.getString("mimeType"), bytes);
        final String filename = sanitizeFilename(call.getString("filename"), mimeType);

        // API 28 이하에서만 공용 다운로드 폴더 저장에 WRITE_EXTERNAL_STORAGE 권한이 필요하다.
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P
                && ContextCompat.checkSelfPermission(getContext(), Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            pendingSave = new PendingFile(call, bytes, filename, mimeType);
            requestPermissionForAlias(PERMISSION_STORAGE, call, "storagePermissionCallback");
            return;
        }
        doSaveFile(call, bytes, filename, mimeType);
    }

    @PermissionCallback
    private void storagePermissionCallback(PluginCall call) {
        PendingFile pending = pendingSave;
        pendingSave = null;
        if (pending == null) {
            call.reject("저장할 파일 정보가 없습니다");
            return;
        }
        if (getPermissionState(PERMISSION_STORAGE) != PermissionState.GRANTED) {
            call.reject("파일 저장 권한이 필요합니다");
            return;
        }
        doSaveFile(pending.call, pending.bytes, pending.filename, pending.mimeType);
    }

    private void doSaveFile(PluginCall call, byte[] bytes, String filename, String mimeType) {
        try {
            String displayName = filename;
            String uriStr;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentResolver resolver = getContext().getContentResolver();
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, filename);
                values.put(MediaStore.MediaColumns.MIME_TYPE, mimeType);
                Uri collection;
                if (isImageMime(mimeType)) {
                    values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + ALBUM_DIR);
                    collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
                } else {
                    values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                    collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
                }
                values.put(MediaStore.MediaColumns.IS_PENDING, 1);
                Uri item = resolver.insert(collection, values);
                if (item == null) {
                    call.reject("저장 위치를 만들지 못했습니다");
                    return;
                }
                OutputStream os = null;
                try {
                    os = resolver.openOutputStream(item);
                    if (os == null) {
                        throw new java.io.IOException("출력 스트림을 열지 못했습니다");
                    }
                    os.write(bytes);
                    os.flush();
                } finally {
                    if (os != null) {
                        try {
                            os.close();
                        } catch (Exception ignored) {
                        }
                    }
                }
                ContentValues done = new ContentValues();
                done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                resolver.update(item, done, null, null);

                String actualName = queryDisplayName(resolver, item);
                if (actualName != null && !actualName.isEmpty()) {
                    displayName = actualName;
                }
                uriStr = item.toString();
            } else {
                File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                if (!dir.exists()) {
                    dir.mkdirs();
                }
                File outFile = uniqueFile(dir, filename);
                FileOutputStream fos = new FileOutputStream(outFile);
                try {
                    fos.write(bytes);
                    fos.flush();
                } finally {
                    fos.close();
                }
                displayName = outFile.getName();
                uriStr = Uri.fromFile(outFile).toString();
            }
            JSObject result = new JSObject();
            result.put("ok", true);
            result.put("displayName", displayName);
            result.put("uri", uriStr);
            call.resolve(result);
        } catch (Exception e) {
            call.reject("파일 저장에 실패했습니다: " + e.getMessage(), e);
        }
    }

    private String queryDisplayName(ContentResolver resolver, Uri item) {
        Cursor c = null;
        try {
            c = resolver.query(item, new String[] { MediaStore.MediaColumns.DISPLAY_NAME }, null, null, null);
            if (c != null && c.moveToFirst()) {
                return c.getString(0);
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) {
                try {
                    c.close();
                } catch (Exception ignored) {
                }
            }
        }
        return null;
    }

    /* ---------------- shareFile ---------------- */

    @PluginMethod
    public void shareFile(final PluginCall call) {
        final byte[] bytes = decodePayload(call);
        if (bytes == null) {
            call.reject("공유할 파일 데이터(dataUrl 또는 base64)가 없습니다");
            return;
        }
        final String mimeType = normalizeMime(call.getString("mimeType"), bytes);
        final String filename = sanitizeFilename(call.getString("filename"), mimeType);
        String title = call.getString("title");
        if (title == null || title.trim().isEmpty()) {
            title = filename;
        }
        try {
            File dir = new File(getContext().getCacheDir(), SHARE_DIR);
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File[] olds = dir.listFiles();
            if (olds != null) {
                for (File f : olds) {
                    if (f.isFile()) {
                        f.delete();
                    }
                }
            }
            File outFile = new File(dir, filename);
            FileOutputStream fos = new FileOutputStream(outFile);
            try {
                fos.write(bytes);
                fos.flush();
            } finally {
                fos.close();
            }

            String authority = getContext().getPackageName() + ".fileprovider";
            Uri uri = FileProvider.getUriForFile(getContext(), authority, outFile);

            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType(mimeType);
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.putExtra(Intent.EXTRA_SUBJECT, title);
            send.putExtra(Intent.EXTRA_TITLE, title);
            send.setClipData(ClipData.newRawUri(filename, uri));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

            Intent chooser = Intent.createChooser(send, title);
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (getActivity() != null) {
                getActivity().startActivity(chooser);
            } else {
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                getContext().startActivity(chooser);
            }

            JSObject result = new JSObject();
            result.put("ok", true);
            result.put("uri", uri.toString());
            call.resolve(result);
        } catch (Exception e) {
            call.reject("공유 시트를 열지 못했습니다: " + e.getMessage(), e);
        }
    }

    /* ---------------- printPdf ---------------- */

    @PluginMethod
    public void printPdf(final PluginCall call) {
        final byte[] bytes = decodePayload(call);
        if (bytes == null || bytes.length < 5) {
            call.reject("인쇄할 PDF 데이터(dataUrl 또는 base64)가 없습니다");
            return;
        }
        String title = call.getString("title");
        if (title == null || title.trim().isEmpty()) {
            title = call.getString("jobName");
        }
        if (title == null || title.trim().isEmpty()) {
            title = "공무원 실무 도구함 문서";
        }
        try {
            PrintManager printManager = (PrintManager) getContext().getSystemService(Context.PRINT_SERVICE);
            if (printManager == null) {
                call.reject("인쇄 서비스를 사용할 수 없습니다");
                return;
            }
            PrintAttributes attributes = new PrintAttributes.Builder()
                    .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                    .setResolution(new PrintAttributes.Resolution("pdf", "PDF", 300, 300))
                    .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                    .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                    .build();
            PdfPrintAdapter adapter = new PdfPrintAdapter(title, bytes, countPdfPages(bytes));
            printManager.print(title, adapter, attributes);

            JSObject result = new JSObject();
            result.put("ok", true);
            result.put("pages", countPdfPages(bytes));
            call.resolve(result);
        } catch (Exception e) {
            call.reject("인쇄 미리보기를 열지 못했습니다: " + e.getMessage(), e);
        }
    }

    /* ---------------- printImage ---------------- */

    @PluginMethod
    public void printImage(final PluginCall call) {
        final byte[] bytes = decodePayload(call);
        if (bytes == null) {
            call.reject("인쇄할 이미지 데이터(dataUrl 또는 base64)가 없습니다");
            return;
        }
        String title = call.getString("title");
        if (title == null || title.trim().isEmpty()) {
            title = "공무원 실무 도구함 이미지";
        }
        final Bitmap bitmap;
        try {
            bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        } catch (Exception e) {
            call.reject("이미지를 디코딩하지 못했습니다: " + e.getMessage(), e);
            return;
        }
        if (bitmap == null) {
            call.reject("이미지를 디코딩하지 못했습니다");
            return;
        }
        try {
            // 이미지를 A4 한 페이지 PDF로 만든 뒤 시스템 인쇄 시트로 넘긴다 (PrintHelper 의존성 없이 프레임워크 PdfDocument 사용).
            int pageW = 595, pageH = 842;
            PdfDocument doc = new PdfDocument();
            PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(pageW, pageH, 1).create();
            PdfDocument.Page page = doc.startPage(info);
            float scale = Math.min((float) pageW / bitmap.getWidth(), (float) pageH / bitmap.getHeight());
            float dw = bitmap.getWidth() * scale;
            float dh = bitmap.getHeight() * scale;
            float dx = (pageW - dw) / 2f;
            float dy = (pageH - dh) / 2f;
            page.getCanvas().drawBitmap(bitmap, null, new RectF(dx, dy, dx + dw, dy + dh), null);
            doc.finishPage(page);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            doc.writeTo(bos);
            doc.close();
            byte[] pdf = bos.toByteArray();

            PrintManager printManager = (PrintManager) getContext().getSystemService(Context.PRINT_SERVICE);
            if (printManager == null) {
                call.reject("인쇄 서비스를 사용할 수 없습니다");
                return;
            }
            PrintAttributes attributes = new PrintAttributes.Builder()
                    .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                    .setResolution(new PrintAttributes.Resolution("pdf", "PDF", 300, 300))
                    .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                    .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                    .build();
            printManager.print(title, new PdfPrintAdapter(title, pdf, 1), attributes);

            JSObject result = new JSObject();
            result.put("ok", true);
            call.resolve(result);
        } catch (Exception e) {
            call.reject("인쇄 미리보기를 열지 못했습니다: " + e.getMessage(), e);
        }
    }

    /** 시스템 인쇄 스풀러가 PDF를 그대로 읽어 다페이지 인쇄·PDF 저장을 할 수 있도록 PDF 바이트를 전달한다. */
    private static class PdfPrintAdapter extends PrintDocumentAdapter {
        private final String jobName;
        private final byte[] pdfBytes;
        private final int pageCount;

        PdfPrintAdapter(String jobName, byte[] pdfBytes, int pageCount) {
            this.jobName = jobName;
            this.pdfBytes = pdfBytes;
            this.pageCount = Math.max(1, pageCount);
        }

        @Override
        public void onLayout(PrintAttributes oldAttributes, PrintAttributes newAttributes,
                             CancellationSignal cancellationSignal, LayoutResultCallback callback, Bundle extras) {
            if (cancellationSignal != null && cancellationSignal.isCanceled()) {
                callback.onLayoutCancelled();
                return;
            }
            PrintDocumentInfo info = new PrintDocumentInfo.Builder(jobName + ".pdf")
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(pageCount)
                    .build();
            callback.onLayoutFinished(info, oldAttributes == null || !newAttributes.equals(oldAttributes));
        }

        @Override
        public void onWrite(PageRange[] pages, ParcelFileDescriptor destination,
                            CancellationSignal cancellationSignal, WriteResultCallback callback) {
            if (cancellationSignal != null && cancellationSignal.isCanceled()) {
                callback.onWriteCancelled();
                return;
            }
            FileOutputStream fos = null;
            try {
                fos = new FileOutputStream(destination.getFileDescriptor());
                fos.write(pdfBytes);
                fos.flush();
                callback.onWriteFinished(new PageRange[] { PageRange.ALL_PAGES });
            } catch (Exception e) {
                callback.onWriteFailed(e.getMessage());
            } finally {
                if (fos != null) {
                    try {
                        fos.close();
                    } catch (Exception ignored) {
                    }
                }
            }
        }
    }

    /* ---------------- helpers ---------------- */

    /** JS 생성 PDF의 Pages 객체(/Count N)에서 페이지 수를 읽는다. */
    private int countPdfPages(byte[] bytes) {
        int len = Math.min(bytes.length, 8192);
        String head = new String(bytes, 0, len, StandardCharsets.ISO_8859_1);
        Matcher m = Pattern.compile("/Count\\s+(\\d+)").matcher(head);
        if (m.find()) {
            try {
                int n = Integer.parseInt(m.group(1));
                if (n > 0) {
                    return n;
                }
            } catch (Exception ignored) {
            }
        }
        Matcher p = Pattern.compile("/Type\\s*/Page[^s]").matcher(head);
        int count = 0;
        while (p.find()) {
            count++;
        }
        return Math.max(1, count);
    }

    private byte[] decodePayload(PluginCall call) {
        String dataUrl = call.getString("dataUrl");
        String base64 = call.getString("base64");
        String raw = null;
        if (dataUrl != null && !dataUrl.trim().isEmpty()) {
            String t = dataUrl.trim();
            int comma = t.indexOf(',');
            raw = (t.startsWith("data:") && comma > 0) ? t.substring(comma + 1) : t;
        } else if (base64 != null && !base64.trim().isEmpty()) {
            raw = base64.trim();
        }
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        raw = raw.replaceAll("\\s+", "");
        return Base64.decode(raw, Base64.DEFAULT);
    }

    private String normalizeMime(String mimeType, byte[] bytes) {
        String m = mimeType == null ? "" : mimeType.trim().toLowerCase();
        if (!m.isEmpty()) {
            return m;
        }
        if (bytes.length >= 4 && bytes[0] == 0x25 && bytes[1] == 0x50 && bytes[2] == 0x44 && bytes[3] == 0x46) {
            return "application/pdf";
        }
        if (bytes.length >= 8 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4E && bytes[3] == 0x47) {
            return "image/png";
        }
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8) {
            return "image/jpeg";
        }
        return "application/octet-stream";
    }

    private boolean isImageMime(String mimeType) {
        String m = mimeType == null ? "" : mimeType.toLowerCase();
        return m.startsWith("image/");
    }

    private String sanitizeFilename(String filename, String mimeType) {
        String name = filename == null ? "" : filename.trim();
        name = name.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]", "_");
        if (name.isEmpty()) {
            name = "export_" + System.currentTimeMillis();
        }
        if (!name.contains(".")) {
            if ("application/pdf".equalsIgnoreCase(mimeType)) {
                name = name + ".pdf";
            } else if ("image/png".equalsIgnoreCase(mimeType)) {
                name = name + ".png";
            } else if ("image/jpeg".equalsIgnoreCase(mimeType)) {
                name = name + ".jpg";
            }
        }
        return name;
    }

    private File uniqueFile(File dir, String filename) {
        File f = new File(dir, filename);
        if (!f.exists()) {
            return f;
        }
        int dot = filename.lastIndexOf('.');
        String base = dot > 0 ? filename.substring(0, dot) : filename;
        String ext = dot > 0 ? filename.substring(dot) : "";
        int idx = 1;
        while (f.exists()) {
            f = new File(dir, base + "_" + idx + ext);
            idx++;
        }
        return f;
    }
}
