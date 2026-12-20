package com.tipdam.gongmuwontools;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions;

/**
 * 온디바이스 영수증 OCR 플러그인 (Google ML Kit 한국어 텍스트 인식 · 번들 모델, 오프라인).
 *
 * JS 호출 예:
 *   Capacitor.Plugins.ReceiptOcr.recognize({ dataUrl: "data:image/jpeg;base64,..." })
 * 반환: { text: "인식된 전체 텍스트" }
 */
@CapacitorPlugin(name = "ReceiptOcr")
public class ReceiptOcrPlugin extends Plugin {

    @PluginMethod
    public void recognize(PluginCall call) {
        String dataUrl = call.getString("dataUrl");
        if (dataUrl == null || dataUrl.trim().isEmpty()) {
            call.reject("dataUrl is required");
            return;
        }

        final Bitmap bitmap;
        try {
            bitmap = decodeDataUrl(dataUrl);
        } catch (Exception e) {
            call.reject("이미지를 읽지 못했습니다: " + e.getMessage(), e);
            return;
        }
        if (bitmap == null) {
            call.reject("이미지를 디코딩하지 못했습니다");
            return;
        }

        final TextRecognizer recognizer =
                TextRecognition.getClient(new KoreanTextRecognizerOptions.Builder().build());
        InputImage image = InputImage.fromBitmap(bitmap, 0);

        recognizer.process(image)
                .addOnSuccessListener(visionText -> {
                    JSObject result = new JSObject();
                    result.put("text", extractText(visionText));
                    call.resolve(result);
                    recognizer.close();
                })
                .addOnFailureListener(e -> {
                    call.reject("영수증 텍스트 인식에 실패했습니다: " + e.getMessage(), e);
                    recognizer.close();
                });
    }

    private String extractText(Text visionText) {
        if (visionText == null) {
            return "";
        }
        String full = visionText.getText();
        return full == null ? "" : full;
    }

    private Bitmap decodeDataUrl(String dataUrl) {
        String trimmed = dataUrl.trim();
        String base64 = trimmed;
        int comma = trimmed.indexOf(',');
        if (trimmed.startsWith("data:") && comma > 0) {
            base64 = trimmed.substring(comma + 1);
        }
        byte[] bytes = Base64.decode(base64, Base64.DEFAULT);

        // 큰 사진은 메모리 보호를 위해 최대 변 2048px 이하로 샘플링
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        int maxSide = Math.max(bounds.outWidth, bounds.outHeight);
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = 1;
        while (maxSide > 0 && maxSide / opts.inSampleSize > 2048) {
            opts.inSampleSize *= 2;
        }
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
    }
}
