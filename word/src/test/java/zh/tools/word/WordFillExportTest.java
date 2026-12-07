package zh.tools.word;

import org.apache.poi.openxml4j.exceptions.OpenXML4JRuntimeException;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class WordFillExportTest {

    @Test
    void fillsParagraphAndTableAndTransfersOpenDocumentToCaller() throws IOException {
        TrackingInput input = new TrackingInput(template());
        TrackingOutput output = new TrackingOutput();
        WordFillExport export = () -> Collections.singletonMap("name", "Alice");
        try (XWPFDocument result = export.run(input, output)) {
            assertEquals("Hello Alice", result.getParagraphs().get(0).getText());
            assertEquals("Alice", result.getTables().get(0).getRow(0).getCell(0).getText());
            assertNotNull(result.getPackage());
            assertDoesNotThrow(() -> result.write(new ByteArrayOutputStream()));
        }
        assertTrue(output.closed);
        try (XWPFDocument saved = new XWPFDocument(new ByteArrayInputStream(output.toByteArray()))) {
            assertEquals("Hello Alice", saved.getParagraphs().get(0).getText());
        }
        // POI currently closes the caller's template stream while opening the package.
        assertTrue(input.closed);
    }

    @Test
    void preservesDownloadHeadersAndReturnsOpenDocument() throws IOException {
        MockHttpServletResponse response = new MockHttpServletResponse();
        WordFillExport export = () -> Collections.singletonMap("name", "Alice");
        try (XWPFDocument result = export.run(response, new ByteArrayInputStream(template()), "report name")) {
            assertEquals("application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    response.getContentType());
            assertEquals("attachment;filename*=utf-8''report%20name.docx",
                    response.getHeader("Content-Disposition"));
            assertNotNull(result.getPackage());
        }
    }

    @Test
    void closesUnreturnedDocumentOnCallbackFailureButLeavesOutputOwnershipUnchanged() throws IOException {
        XWPFDocument[] captured = {null};
        IllegalStateException failure = new IllegalStateException("fill failed");
        WordFillExport export = new WordFillExport() {
            @Override
            public Map<String, Object> data() {
                return Collections.emptyMap();
            }

            @Override
            public void replaceInAllParagraphs(List<XWPFParagraph> paragraphs, Map<String, Object> values) {
                captured[0] = paragraphs.get(0).getDocument();
                throw failure;
            }
        };
        TrackingOutput output = new TrackingOutput();
        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> export.run(new ByteArrayInputStream(template()), output)));
        assertNotNull(captured[0]);
        assertNull(captured[0].getPackage(), "Unreturned document must be released on failure");
        assertFalse(output.closed, "Failed export must not take ownership of caller output");
    }

    @Test
    void closesUnreturnedDocumentWhenWritingFailsAndPreservesPoiExceptionType() throws IOException {
        XWPFDocument[] captured = {null};
        WordFillExport export = new WordFillExport() {
            @Override
            public Map<String, Object> data() {
                return Collections.emptyMap();
            }

            @Override
            public void replaceInAllParagraphs(List<XWPFParagraph> paragraphs, Map<String, Object> values) {
                captured[0] = paragraphs.get(0).getDocument();
                WordFillExport.super.replaceInAllParagraphs(paragraphs, values);
            }
        };
        IOException failure = new IOException("write failed");
        OutputStream output = new OutputStream() {
            @Override
            public void write(int value) throws IOException {
                throw failure;
            }
        };
        assertThrows(OpenXML4JRuntimeException.class,
                () -> export.run(new ByteArrayInputStream(template()), output));
        assertNotNull(captured[0]);
        assertNull(captured[0].getPackage());
    }

    @Test
    void closesUnreturnedDocumentWhenCallerOutputCloseFails() throws IOException {
        XWPFDocument[] captured = {null};
        WordFillExport export = new WordFillExport() {
            @Override
            public Map<String, Object> data() {
                return Collections.emptyMap();
            }

            @Override
            public void replaceInAllParagraphs(List<XWPFParagraph> paragraphs, Map<String, Object> values) {
                captured[0] = paragraphs.get(0).getDocument();
            }
        };
        IOException failure = new IOException("close failed");
        ByteArrayOutputStream output = new ByteArrayOutputStream() {
            @Override
            public void close() throws IOException {
                throw failure;
            }
        };
        assertSame(failure, assertThrows(IOException.class,
                () -> export.run(new ByteArrayInputStream(template()), output)));
        assertNotNull(captured[0]);
        assertNull(captured[0].getPackage());
    }

    private static byte[] template() throws IOException {
        try (XWPFDocument document = new XWPFDocument()) {
            document.createParagraph().createRun().setText("Hello <<name>>");
            document.createTable(1, 1).getRow(0).getCell(0).setText("<<name>>");
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            document.write(output);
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

    private static class TrackingOutput extends ByteArrayOutputStream {
        boolean closed;

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }
    }
}
