package com.farm.oilpalm.service;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import javax.imageio.ImageIO;
import org.springframework.stereotype.Service;

@Service
public class TableImageService {

    public byte[] renderTablePng(
            String title, List<String> headers, List<List<String>> rows, int[] colWidths)
            throws IOException {
        return renderTablePng(
                title,
                headers,
                rows,
                colWidths,
                new Color(27, 94, 32),
                new Color(220, 237, 200),
                new Color(241, 248, 233));
    }

    public byte[] renderTablePng(
            String title,
            List<String> headers,
            List<List<String>> rows,
            int[] colWidths,
            Color bannerColor,
            Color colHeaderBg,
            Color altRowBg)
            throws IOException {
        int padding = 24;
        int headerHeight = 56;
        int colHeaderHeight = 42;
        int rowHeight = 38;

        int tableWidth = 0;
        for (int w : colWidths) {
            tableWidth += w;
        }
        int width = tableWidth + (padding * 2);
        int height = padding + headerHeight + colHeaderHeight + (rows.size() * rowHeight) + padding;

        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(
            RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(
            RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        g.setColor(new Color(248, 250, 248));
        g.fillRect(0, 0, width, height);

        g.setColor(bannerColor);
        g.fillRoundRect(padding, padding, tableWidth, headerHeight, 10, 10);
        g.setColor(Color.WHITE);
        drawMixedString(g, title, padding + 16, padding + 35, Font.BOLD, 20);

        int y = padding + headerHeight + 4;
        g.setColor(colHeaderBg);
        g.fillRect(padding, y, tableWidth, colHeaderHeight);
        g.setColor(bannerColor.darker());
        // Header text drawn with drawMixedString

        int x = padding;
        for (int i = 0; i < headers.size(); i++) {
            drawMixedString(g, headers.get(i), x + 10, y + 26, Font.BOLD, 14);
            x += colWidths[i];
        }

        y += colHeaderHeight;
        // Row text drawn with drawMixedString
        for (int r = 0; r < rows.size(); r++) {
            g.setColor(r % 2 == 0 ? Color.WHITE : altRowBg);
            g.fillRect(padding, y, tableWidth, rowHeight);

            g.setColor(new Color(200, 215, 200));
            g.setStroke(new BasicStroke(1f));
            g.drawLine(padding, y + rowHeight, padding + tableWidth, y + rowHeight);

            x = padding;
            g.setColor(new Color(33, 33, 33));
            List<String> row = rows.get(r);
            for (int c = 0; c < row.size(); c++) {
                drawMixedString(g, row.get(c), x + 10, y + 24, Font.PLAIN, 14);
                x += colWidths[c];
            }
            y += rowHeight;
        }

        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static Font teluguRegular;
    private static Font teluguBold;

    public static Font resolveUiFont(int style, int size) {
        try {
            if (style == Font.BOLD) {
                if (teluguBold == null) {
                    java.io.File f = new java.io.File("/usr/share/fonts/truetype/noto/NotoSansTelugu-Bold.ttf");
                    if (f.exists()) {
                        teluguBold = Font.createFont(Font.TRUETYPE_FONT, f);
                    }
                }
                if (teluguBold != null) {
                    return teluguBold.deriveFont((float) size);
                }
            }
            if (teluguRegular == null) {
                java.io.File f = new java.io.File("/usr/share/fonts/truetype/noto/NotoSansTelugu-Regular.ttf");
                if (f.exists()) {
                    teluguRegular = Font.createFont(Font.TRUETYPE_FONT, f);
                }
            }
            if (teluguRegular != null) {
                return teluguRegular.deriveFont(style, (float) size);
            }
        } catch (Exception ignored) {
        }
        return new Font("DejaVu Sans", style, size);
    }

    private static Font loadTtf(String path, int style, float size) {
        try {
            java.io.File f = new java.io.File(path);
            if (f.exists()) {
                return Font.createFont(Font.TRUETYPE_FONT, f).deriveFont(size);
            }
        } catch (Exception ignored) {
        }
        return new Font("DejaVu Sans", style, (int) size);
    }

    public static Font resolveTeluguFont(int style, int size) {
        String path = (style == Font.BOLD)
            ? "/usr/share/fonts/truetype/noto/NotoSansTelugu-Bold.ttf"
            : "/usr/share/fonts/truetype/noto/NotoSansTelugu-Regular.ttf";
        return loadTtf(path, style, size);
    }

    public static Font resolveLatinFont(int style, int size) {
        String path = (style == Font.BOLD)
            ? "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
            : "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf";
        return loadTtf(path, style, size);
    }

    public static void drawMixedString(Graphics2D g, String text, int x, int y, int style, int size) {
        if (text == null || text.isEmpty()) return;
        Font latinFont = resolveLatinFont(style, size);
        Font teluguFont = resolveTeluguFont(style, size);

        java.text.AttributedString as = new java.text.AttributedString(text);
        int len = text.length();
        for (int i = 0; i < len; ) {
            int cp = text.codePointAt(i);
            int charCount = Character.charCount(cp);
            boolean isTelugu = (cp >= 0x0C00 && cp <= 0x0C7F);
            as.addAttribute(java.awt.font.TextAttribute.FONT, isTelugu ? teluguFont : latinFont, i, i + charCount);
            i += charCount;
        }
        g.drawString(as.getIterator(), x, y);
    }
}
