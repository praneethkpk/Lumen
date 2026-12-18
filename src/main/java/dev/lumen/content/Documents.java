package dev.lumen.content;

import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.extractor.ExtractorFactory;

final class Documents {
    static final int LIMIT = 200 * 1024;
    static final long MAX_OFFICE = 32L << 20;

    private static class Detector {
        private static final org.apache.tika.Tika INSTANCE = new org.apache.tika.Tika();
    }

    static boolean structured(String ext) {
        return switch (ext) {
            case "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx" -> true;
            default -> false;
        };
    }

    static String read(Path path, String ext) throws IOException {
        byte[] head;
        try (var stream = Files.newInputStream(path)) {
            head = stream.readNBytes(structured(ext) ? 1024 : LIMIT);
        }
        if (!structured(ext)) {
            for (byte b : head) if (b >= 0 && b < 32 && b != 9 && b != 10 && b != 12 && b != 13) return "";
            String text = new String(head, StandardCharsets.UTF_8);
            if (text.indexOf('\ufffd') >= 0 && text.indexOf('\ufffd') < text.length() - 1) return "";
            return text;
        }
        String type = Detector.INSTANCE.detect(head);
        if (ext.equals("pdf")) {
            if (!type.equals("application/pdf")) return "";
            try (var doc = Loader.loadPDF(path.toFile())) {
                if (!doc.getCurrentAccessPermission().canExtractContent()) return "";
                var stripper = new PDFTextStripper();
                var text = new StringWriter();
                try {
                    stripper.writeText(doc, new Writer() {
                        @Override public void write(char[] buf, int offset, int length) throws IOException {
                            int count = Math.min(length, LIMIT - text.getBuffer().length());
                            text.write(buf, offset, count);
                            if (count < length) throw new EOFException("Preview limit");
                        }
                        @Override public void flush() {}
                        @Override public void close() {}
                    });
                } catch (EOFException limit) {
                    if (text.getBuffer().length() < LIMIT) throw limit;
                }
                return cap(text.toString());
            }
        }
        if (!type.contains("ooxml") && !type.contains("zip") && !type.contains("office") && !type.contains("ole")
                && !type.contains("msword") && !type.contains("ms-excel") && !type.contains("powerpoint")) return "";
        try (var stream = Files.newInputStream(path);
             var extractor = ExtractorFactory.createExtractor(stream)) {
            return cap(extractor.getText());
        }
    }

    private static String cap(String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        return bytes.length <= LIMIT ? text : new String(bytes, 0, LIMIT, StandardCharsets.UTF_8);
    }
}
