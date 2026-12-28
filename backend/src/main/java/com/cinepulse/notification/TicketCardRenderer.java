package com.cinepulse.notification;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.EnumMap;
import java.util.Map;

/**
 * Pure-Java headless renderer for CinePulse's dark-navy digital ticket stub PNG and
 * scannable ZXing QR PNG (matches the web DigitalTicketStub styling).
 */
final class TicketCardRenderer {

    private static final Color BG_DARK = new Color(0x0F, 0x15, 0x26);
    private static final Color BG_HEADER_LEFT = new Color(0x16, 0x1B, 0x33);
    private static final Color BG_HEADER_RIGHT = new Color(0x52, 0x18, 0x2C);
    private static final Color BORDER_SUBTLE = new Color(0x28, 0x31, 0x4E);
    private static final Color TEXT_PRIMARY = new Color(0xF8, 0xFA, 0xFC);
    private static final Color TEXT_SECONDARY = new Color(0xB6, 0xC0, 0xD6);
    private static final Color TEXT_MUTED = new Color(0x7F, 0x8C, 0xA8);
    private static final Color BADGE_BG = new Color(0x0D, 0x35, 0x27);
    private static final Color BADGE_TEXT = new Color(0x34, 0xD3, 0x99);
    private static final Color BADGE_BORDER = new Color(0x1B, 0x6B, 0x4F);
    private static final Color NOTCH_OUTER = new Color(0x07, 0x0A, 0x14);

    private TicketCardRenderer() {
    }

    record TicketCardData(
            String movieTitle,
            String metaLine,
            String venueLine,
            String showtimeLine,
            String seatsLine,
            String bookingRef,
            String ticketCode,
            String statusLabel
    ) {
    }

    static byte[] renderQrPng(String payload, int sizePx) throws WriterException, IOException {
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
        hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
        hints.put(EncodeHintType.MARGIN, 2);

        BitMatrix matrix = new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, sizePx, sizePx, hints);
        int w = matrix.getWidth();
        int h = matrix.getHeight();
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                img.setRGB(x, y, matrix.get(x, y) ? 0x000000 : 0xFFFFFF);
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "PNG", out);
        return out.toByteArray();
    }

    static byte[] renderTicketStubPng(TicketCardData data, byte[] qrPngBytes) throws IOException {
        final int width = 820;
        final int height = 650;
        final int pad = 28;
        final int cardX = pad;
        final int cardY = pad;
        final int cardW = width - pad * 2;
        final int cardH = height - pad * 2;
        final int headerH = 152;
        final int perfY = cardY + headerH + 92;

        BufferedImage canvas = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = canvas.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);

            // Outer backdrop
            g.setColor(NOTCH_OUTER);
            g.fillRect(0, 0, width, height);

            // Main rounded card
            RoundRectangle2D cardShape = new RoundRectangle2D.Float(cardX, cardY, cardW, cardH, 28, 28);
            g.setClip(cardShape);
            g.setColor(BG_DARK);
            g.fillRect(cardX, cardY, cardW, cardH);

            // Crimson-tinted header gradient (matches web ticket stub)
            g.setPaint(new GradientPaint(cardX, cardY, BG_HEADER_LEFT, cardX + cardW, cardY + headerH, BG_HEADER_RIGHT));
            g.fillRect(cardX, cardY, cardW, headerH);

            // Subtle header bottom hairline
            g.setColor(new Color(255, 255, 255, 22));
            g.fillRect(cardX, cardY + headerH - 1, cardW, 1);

            // Title badge bar / CinePulse mini emblem + movie details
            int textX = cardX + 36;
            int maxTitleW = cardW - 210;
            g.setColor(TEXT_PRIMARY);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 30));
            g.drawString(truncate(data.movieTitle(), g.getFontMetrics(), maxTitleW), textX, cardY + 56);

            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 17));
            g.setColor(TEXT_SECONDARY);
            g.drawString(truncate(data.metaLine(), g.getFontMetrics(), cardW - 180), textX, cardY + 86);
            g.drawString(truncate(data.venueLine(), g.getFontMetrics(), cardW - 100), textX, cardY + 112);
            g.setColor(TEXT_MUTED);
            g.drawString(truncate(data.showtimeLine(), g.getFontMetrics(), cardW - 100), textX, cardY + 136);

            // ACTIVE pill badge top-right
            String status = data.statusLabel() == null || data.statusLabel().isBlank() ? "ACTIVE" : data.statusLabel();
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
            FontMetrics badgeFm = g.getFontMetrics();
            int bw = badgeFm.stringWidth(status) + 32;
            int bh = 30;
            int bx = cardX + cardW - bw - 32;
            int by = cardY + 32;
            g.setColor(BADGE_BG);
            g.fillRoundRect(bx, by, bw, bh, 30, 30);
            g.setColor(BADGE_BORDER);
            g.setStroke(new BasicStroke(1.5f));
            g.drawRoundRect(bx, by, bw, bh, 30, 30);
            g.setColor(BADGE_TEXT);
            g.drawString(status, bx + 16, by + 20);

            // Middle row: SEATS (left) & BOOKING REF (right)
            int midLabelY = cardY + headerH + 34;
            int midValueY = midLabelY + 28;
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
            g.setColor(TEXT_MUTED);
            g.drawString("SEATS", textX, midLabelY);

            String refLabel = "BOOKING REF";
            int refLabelW = g.getFontMetrics().stringWidth(refLabel);
            g.drawString(refLabel, cardX + cardW - 36 - refLabelW, midLabelY);

            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 18));
            g.setColor(TEXT_PRIMARY);
            g.drawString(truncate(data.seatsLine(), g.getFontMetrics(), cardW - 290), textX, midValueY);

            g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 18));
            String refVal = data.bookingRef() == null ? "" : data.bookingRef();
            int refValW = g.getFontMetrics().stringWidth(refVal);
            g.drawString(refVal, cardX + cardW - 36 - refValW, midValueY);

            // Dashed perforation line
            g.setColor(BORDER_SUBTLE);
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{8f, 8f}, 0f));
            g.drawLine(cardX + 20, perfY, cardX + cardW - 20, perfY);
            g.setStroke(new BasicStroke(1f));

            // QR white rounded container
            int qrBoxSize = 236;
            int qrBoxX = cardX + (cardW - qrBoxSize) / 2;
            int qrBoxY = perfY + 26;
            g.setColor(Color.WHITE);
            g.fillRoundRect(qrBoxX, qrBoxY, qrBoxSize, qrBoxSize, 20, 20);

            if (qrPngBytes != null && qrPngBytes.length > 0) {
                BufferedImage qrImg = ImageIO.read(new ByteArrayInputStream(qrPngBytes));
                if (qrImg != null) {
                    int qrPad = 14;
                    g.drawImage(qrImg, qrBoxX + qrPad, qrBoxY + qrPad,
                            qrBoxSize - qrPad * 2, qrBoxSize - qrPad * 2, null);
                }
            }

            // Ticket Code caption + value
            String cap = "Ticket Code";
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
            g.setColor(TEXT_MUTED);
            g.drawString(cap, cardX + (cardW - g.getFontMetrics().stringWidth(cap)) / 2, qrBoxY + qrBoxSize + 30);

            String code = data.ticketCode() == null ? "" : data.ticketCode();
            g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 19));
            g.setColor(TEXT_PRIMARY);
            g.drawString(code, cardX + (cardW - g.getFontMetrics().stringWidth(code)) / 2, qrBoxY + qrBoxSize + 58);

            // Reset clip for outer border & perforation notches
            g.setClip(null);
            g.setColor(BORDER_SUBTLE);
            g.setStroke(new BasicStroke(1.5f));
            g.draw(cardShape);

            // Left & right cutout notches
            int r = 14;
            g.setColor(NOTCH_OUTER);
            g.fillOval(cardX - r, perfY - r, r * 2, r * 2);
            g.fillOval(cardX + cardW - r, perfY - r, r * 2, r * 2);
        } finally {
            g.dispose();
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(canvas, "PNG", out);
        return out.toByteArray();
    }

    private static String truncate(String s, FontMetrics fm, int maxWidth) {
        if (s == null) return "";
        if (fm.stringWidth(s) <= maxWidth) return s;
        String ellipsis = "...";
        int cut = s.length();
        while (cut > 0 && fm.stringWidth(s.substring(0, cut) + ellipsis) > maxWidth) {
            cut--;
        }
        return s.substring(0, cut) + ellipsis;
    }
}
