package com.tipdam.gongmuwontools;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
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

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 온디바이스 영수증 OCR 플러그인 (Google ML Kit 한국어 텍스트 인식 · 번들 모델, 오프라인).
 *
 * JS 호출 예:
 *   Capacitor.Plugins.ReceiptOcr.recognize({ dataUrl: "data:image/jpeg;base64,..." })
 * 반환: { text: "인식된 전체 텍스트" }
 *
 * v1.3: TextRecognizer 인스턴스를 플러그인 필드로 지연 생성·재사용하고,
 *       텍스트 블록 순서 대신 모든 Text.Line을 Y좌표(세로 중심) 기준으로 정렬해
 *       같은 가로줄의 왼쪽 열·오른쪽 열 라인을 한 줄로 합쳐 출력한다.
 */
@CapacitorPlugin(name = "ReceiptOcr")
public class ReceiptOcrPlugin extends Plugin {

    /** 같은 가로줄로 볼 세로 중심 거리 허용치 (줄 높이 대비 배수). */
    private static final float SAME_ROW_RATIO = 0.55f;

    private TextRecognizer recognizer;

    private static class LineItem {
        final String text;
        final int centerY;
        final int left;
        final int height;

        LineItem(String text, int centerY, int left, int height) {
            this.text = text;
            this.centerY = centerY;
            this.left = left;
            this.height = height;
        }
    }

    private TextRecognizer getRecognizer() {
        if (recognizer == null) {
            recognizer = TextRecognition.getClient(new KoreanTextRecognizerOptions.Builder().build());
        }
        return recognizer;
    }

    @Override
    protected void handleOnDestroy() {
        if (recognizer != null) {
            try {
                recognizer.close();
            } catch (Exception ignored) {
            }
            recognizer = null;
        }
        super.handleOnDestroy();
    }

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

        // TextRecognizer는 플러그인 필드로 지연 생성해 반복 호출에서 재사용한다 (호출 후 close하지 않음).
        TextRecognizer client = getRecognizer();
        InputImage image = InputImage.fromBitmap(bitmap, 0);

        client.process(image)
                .addOnSuccessListener(visionText -> {
                    JSObject result = new JSObject();
                    result.put("text", extractText(visionText));
                    call.resolve(result);
                })
                .addOnFailureListener(e ->
                        call.reject("영수증 텍스트 인식에 실패했습니다: " + e.getMessage(), e));
    }

    /**
     * ML Kit 결과의 모든 Text.Line을 수집해 Y좌표(세로 중심) 순으로 정렬하고,
     * 같은 가로줄로 판정되는 라인(세로 중심 거리 <= 줄 높이의 0.55배)을
     * 왼쪽→오른쪽 순으로 공백 한 칸으로 이어 한 줄로 만든다.
     * boundingBox가 없는 라인은 위치를 알 수 없으므로 원래 순서대로 맨 뒤에 별도 줄로 붙인다.
     */
    private String extractText(Text visionText) {
        if (visionText == null) {
            return "";
        }
        List<LineItem> items = new ArrayList<>();
        List<String> noBox = new ArrayList<>();
        List<Text.TextBlock> blocks = visionText.getTextBlocks();
        if (blocks != null) {
            for (Text.TextBlock block : blocks) {
                if (block == null || block.getLines() == null) {
                    continue;
                }
                for (Text.Line line : block.getLines()) {
                    if (line == null) {
                        continue;
                    }
                    String text = line.getText();
                    if (text == null) {
                        continue;
                    }
                    text = text.trim();
                    if (text.isEmpty()) {
                        continue;
                    }
                    Rect box = null;
                    try {
                        box = line.getBoundingBox();
                    } catch (Exception ignored) {
                    }
                    if (box == null || box.height() <= 0) {
                        noBox.add(text);
                    } else {
                        items.add(new LineItem(text, box.centerY(), box.left, box.height()));
                    }
                }
            }
        }
        if (items.isEmpty() && noBox.isEmpty()) {
            String full = visionText.getText();
            return full == null ? "" : full.trim();
        }

        Collections.sort(items, new Comparator<LineItem>() {
            @Override
            public int compare(LineItem a, LineItem b) {
                if (a.centerY != b.centerY) {
                    return Integer.compare(a.centerY, b.centerY);
                }
                return Integer.compare(a.left, b.left);
            }
        });

        StringBuilder sb = new StringBuilder();
        List<LineItem> row = new ArrayList<>();
        int rowTopCenter = 0;
        int rowHeight = 0;
        for (LineItem it : items) {
            if (row.isEmpty()) {
                row.add(it);
                rowTopCenter = it.centerY;
                rowHeight = it.height;
                continue;
            }
            int refHeight = Math.max(rowHeight, it.height);
            if (Math.abs(it.centerY - rowTopCenter) <= refHeight * SAME_ROW_RATIO) {
                row.add(it);
                if (it.height > rowHeight) {
                    rowHeight = it.height;
                }
            } else {
                flushRow(sb, row);
                row.clear();
                row.add(it);
                rowTopCenter = it.centerY;
                rowHeight = it.height;
            }
        }
        if (!row.isEmpty()) {
            flushRow(sb, row);
        }
        for (String t : noBox) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(t);
        }
        return sb.toString();
    }

    private void flushRow(StringBuilder sb, List<LineItem> row) {
        Collections.sort(row, new Comparator<LineItem>() {
            @Override
            public int compare(LineItem a, LineItem b) {
                return Integer.compare(a.left, b.left);
            }
        });
        if (sb.length() > 0) {
            sb.append('\n');
        }
        for (int i = 0; i < row.size(); i++) {
            if (i > 0) {
                sb.append(' ');
            }
            sb.append(row.get(i).text);
        }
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
