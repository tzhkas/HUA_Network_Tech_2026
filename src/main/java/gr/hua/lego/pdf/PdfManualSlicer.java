package gr.hua.lego.pdf;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;

public class PdfManualSlicer {

    /**
     * Slices a 1-based page range [startPage, endPage] from the master PDF of a Lego set.
     * If the master PDF does not exist on disk, creates a synthesized fallback PDF so
     * network transmission and testing remain fully operational.
     */
    public static byte[] slicePages(Path pdfPath, int startPage, int endPage, String titleInfo) throws IOException {
        File file = pdfPath.toFile();
        if (file.exists() && file.length() > 0) {
            try (PDDocument sourceDoc = Loader.loadPDF(file)) {
                return slicePages(sourceDoc, startPage, endPage);
            }
        } else {
            // Synthesized fallback sub-PDF for demo/testing when master manual is absent
            return generateMockManual(startPage, endPage, titleInfo);
        }
    }

    /**
     * Slices a 1-based page range [startPage, endPage] from an already-loaded PDDocument.
     */
    public static byte[] slicePages(PDDocument sourceDoc, int startPage, int endPage) throws IOException {
        try (PDDocument slicedDoc = new PDDocument()) {
            int totalPages = sourceDoc.getNumberOfPages();
            int effectiveStart = Math.max(1, startPage);
            int effectiveEnd = Math.min(totalPages, endPage);

            for (int pageNum = effectiveStart; pageNum <= effectiveEnd; pageNum++) {
                PDPage page = sourceDoc.getPage(pageNum - 1);
                slicedDoc.importPage(page);
            }

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            slicedDoc.save(baos);
            return baos.toByteArray();
        }
    }

    /**
     * Generates a lightweight, valid PDF document representing the sliced pages.
     */
    public static byte[] generateMockManual(int startPage, int endPage, String titleInfo) throws IOException {
        try (PDDocument doc = new PDDocument()) {
            PDType1Font fontBold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            PDType1Font fontNormal = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

            for (int p = startPage; p <= endPage; p++) {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);

                try (PDPageContentStream stream = new PDPageContentStream(doc, page)) {
                    // Header banner
                    stream.beginText();
                    stream.setFont(fontBold, 18);
                    stream.newLineAtOffset(50, 750);
                    stream.showText("LEGOSYNC Instruction Manual Slice");
                    stream.endText();

                    // Role / Subsystem info
                    stream.beginText();
                    stream.setFont(fontNormal, 14);
                    stream.newLineAtOffset(50, 710);
                    stream.showText(titleInfo != null ? titleInfo : "Lego Building Instructions");
                    stream.endText();

                    // Page and step details
                    stream.beginText();
                    stream.setFont(fontNormal, 12);
                    stream.newLineAtOffset(50, 670);
                    stream.showText(String.format("Master Manual Page: %d of [%d - %d]", p, startPage, endPage));
                    stream.endText();

                    // Graphic box representing instruction step
                    stream.setLineWidth(2);
                    stream.addRect(50, 200, 495, 430);
                    stream.stroke();

                    stream.beginText();
                    stream.setFont(fontBold, 16);
                    stream.newLineAtOffset(180, 420);
                    stream.showText(String.format("[ STEP INSTRUCTION #%d ]", p));
                    stream.endText();

                    stream.beginText();
                    stream.setFont(fontNormal, 11);
                    stream.newLineAtOffset(150, 390);
                    stream.showText("Refer to physical parts & connect components as indicated.");
                    stream.endText();

                    // Footer
                    stream.beginText();
                    stream.setFont(fontNormal, 10);
                    stream.newLineAtOffset(50, 50);
                    stream.showText(String.format("LEGOSYNC Distributed Manual | Builder Slice Page %d", (p - startPage + 1)));
                    stream.endText();
                }
            }

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            doc.save(baos);
            return baos.toByteArray();
        }
    }
}
