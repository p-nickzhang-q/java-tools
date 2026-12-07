package zh.tools.pdf;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.*;

class PdfUtilTest {

    @Test
    void extractsTextFromGeneratedPdfWithoutClosingCallerInput() throws IOException {
        TrackingInput input = new TrackingInput(pdf());
        assertEquals("Invoice: 42", Util.readPdf(input).trim());
        assertFalse(input.closed);
    }

    @Test
    void invalidPdfStillReturnsEmptyTextWithoutClosingCallerInput() {
        TrackingInput input = new TrackingInput(new byte[]{1, 2, 3});
        assertEquals("", Util.readPdf(input));
        assertFalse(input.closed);
    }

    @Test
    void downloadPreservesHeadersBytesAndCallerInputOwnership() throws IOException {
        byte[] bytes = pdf();
        TrackingInput input = new TrackingInput(bytes);
        MockHttpServletResponse response = new MockHttpServletResponse();
        Util.htmlToPdfReturnProcess(response, "invoice report", input);
        assertEquals("application/pdf", response.getContentType());
        assertEquals("attachment; filename*=UTF-8''invoice%20report.pdf",
                response.getHeader("Content-Disposition"));
        assertArrayEquals(bytes, response.getContentAsByteArray());
        assertFalse(input.closed);
    }

    @Test
    void downloadStillPropagatesReadFailuresWithoutClosingCallerInput() {
        boolean[] closed = {false};
        IOException failure = new IOException("read failed");
        InputStream input = new InputStream() {
            @Override
            public int read() throws IOException {
                throw failure;
            }

            @Override
            public void close() {
                closed[0] = true;
            }
        };
        assertSame(failure, assertThrows(IOException.class, () ->
                Util.htmlToPdfReturnProcess(new MockHttpServletResponse(), "invoice", input)));
        assertFalse(closed[0]);
    }

    private static byte[] pdf() throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(PDType1Font.HELVETICA, 12);
                content.newLineAtOffset(50, 700);
                content.showText("Invoice: 42");
                content.endText();
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            document.save(output);
            return output.toByteArray();
        }
    }

    private static class TrackingInput extends ByteArrayInputStream {
        boolean closed;

        TrackingInput(byte[] bytes) {
            super(bytes);
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }
    }
}
