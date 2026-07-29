package com.sahayak.images;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Stamps EXACT text onto a generated image — a semi-transparent band with
 * auto-sized, auto-wrapped bold type near the bottom. Deterministic on
 * purpose: AI image models misspell words they "draw" (and can't do
 * Devanagari at all), while this renders any text pixel-perfect every time.
 */
final class TextOverlay {

    private TextOverlay() {
    }

    static byte[] apply(byte[] imageBytes, String text) throws IOException {
        BufferedImage source = ImageIO.read(new ByteArrayInputStream(imageBytes));
        if (source == null) {
            throw new IOException("The generated image could not be decoded.");
        }
        int width = source.getWidth();
        int height = source.getHeight();

        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.drawImage(source, 0, 0, null);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);

            String clean = text.strip().replaceAll("\\s+", " ");
            if (clean.length() > 140) {
                clean = clean.substring(0, 140) + "…";
            }

            // Start large, shrink until the text fits in at most 3 lines.
            int size = Math.max(18, width / 12);
            Font font = new Font(Font.SANS_SERIF, Font.BOLD, size);
            List<String> lines = wrap(g.getFontMetrics(font), clean, (int) (width * 0.84));
            while (lines.size() > 3 && size > 16) {
                size -= 2;
                font = new Font(Font.SANS_SERIF, Font.BOLD, size);
                lines = wrap(g.getFontMetrics(font), clean, (int) (width * 0.84));
            }

            FontMetrics fm = g.getFontMetrics(font);
            int lineHeight = fm.getHeight();
            int pad = Math.max(10, lineHeight / 2);
            int bandHeight = lineHeight * lines.size() + pad * 2;
            int bandWidth = (int) (width * 0.92);
            int bandX = (width - bandWidth) / 2;
            int bandY = height - bandHeight - Math.max(14, height / 22);

            g.setColor(new Color(0, 0, 0, 155));
            g.fillRoundRect(bandX, bandY, bandWidth, bandHeight, 26, 26);

            g.setFont(font);
            g.setColor(Color.WHITE);
            int y = bandY + pad + fm.getAscent();
            for (String line : lines) {
                g.drawString(line, (width - fm.stringWidth(line)) / 2, y);
                y += lineHeight;
            }
        } finally {
            g.dispose();
        }

        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        ImageIO.write(out, "png", buffer);
        return buffer.toByteArray();
    }

    /** Greedy word-wrap; a single over-long word is hard-cut rather than overflowing. */
    private static List<String> wrap(FontMetrics fm, String text, int maxWidth) {
        List<String> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String word : text.split(" ")) {
            while (fm.stringWidth(word) > maxWidth && word.length() > 4) {
                word = word.substring(0, word.length() - 2);
            }
            String candidate = current.isEmpty() ? word : current + " " + word;
            if (fm.stringWidth(candidate) <= maxWidth || current.isEmpty()) {
                current = new StringBuilder(candidate);
            } else {
                lines.add(current.toString());
                current = new StringBuilder(word);
            }
        }
        if (!current.isEmpty()) {
            lines.add(current.toString());
        }
        return lines;
    }
}
