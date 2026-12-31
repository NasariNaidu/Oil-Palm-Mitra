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
        g.setFont(new Font("DejaVu Sans", Font.BOLD, 20));
        g.drawString(title, padding + 16, padding + 35);

        int y = padding + headerHeight + 4;
        g.setColor(colHeaderBg);
        g.fillRect(padding, y, tableWidth, colHeaderHeight);
        g.setColor(bannerColor.darker());
        g.setFont(new Font("DejaVu Sans", Font.BOLD, 14));

        int x = padding;
        for (int i = 0; i < headers.size(); i++) {
            g.drawString(headers.get(i), x + 10, y + 26);
            x += colWidths[i];
        }

        y += colHeaderHeight;
        g.setFont(new Font("DejaVu Sans", Font.PLAIN, 14));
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
                g.drawString(row.get(c), x + 10, y + 24);
                x += colWidths[c];
            }
            y += rowHeight;
        }

        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
