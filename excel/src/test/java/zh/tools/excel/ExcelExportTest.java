package zh.tools.excel;

import com.alibaba.excel.annotation.ExcelProperty;
import com.alibaba.excel.write.style.column.AbstractColumnWidthStyleStrategy;
import com.alibaba.excel.write.style.column.LongestMatchColumnWidthStyleStrategy;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import zh.tools.excel.export.ExcelExport;
import zh.tools.excel.export.clazz.ExcelClassExport;
import zh.tools.excel.export.clazz.ExcelMultiClassExport;
import zh.tools.excel.export.clazz.MultiSheetConfig;
import zh.tools.excel.imports.ExcelClassRead;
import zh.tools.excel.export.fill.ExcelFillExport;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.ByteArrayOutputStream;
import javax.servlet.ServletOutputStream;
import javax.servlet.WriteListener;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ExcelExportTest {

    @Test
    void exportsClassRowsWithExistingHeadersAndSheetName() throws IOException {
        ExcelClassExport export = () -> Collections.singletonList(new Row("Alice"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        export.run(response, Row.class, "report name");
        assertEquals("attachment;filename*=utf-8''report%20name.xlsx",
                response.getHeader("Content-Disposition"));
        try (XSSFWorkbook workbook = workbook(response)) {
            assertEquals("sheet1", workbook.getSheetName(0));
            assertEquals("Name", workbook.getSheetAt(0).getRow(0).getCell(0).getStringCellValue());
            assertEquals("Alice", workbook.getSheetAt(0).getRow(1).getCell(0).getStringCellValue());
        }
    }

    @Test
    void exportsDynamicHeadersAndData() throws IOException {
        ExcelExport export = new ExcelExport() {
            @Override
            public List<List<String>> head() {
                return Collections.singletonList(Collections.singletonList("Name"));
            }

            @Override
            public List<List<Object>> contentData(List<List<String>> heads) {
                return Collections.singletonList(Collections.singletonList("Alice"));
            }

            @Override
            public AbstractColumnWidthStyleStrategy registerWriteHandler() {
                return new LongestMatchColumnWidthStyleStrategy();
            }
        };
        MockHttpServletResponse response = new MockHttpServletResponse();
        export.run(response, "report name");
        try (XSSFWorkbook workbook = workbook(response)) {
            assertEquals("report%20name", workbook.getSheetName(0));
            assertEquals("Alice", workbook.getSheetAt(0).getRow(1).getCell(0).getStringCellValue());
        }
    }

    @Test
    void preservesMultiSheetInsertionOrderAndContent() throws IOException {
        LinkedHashMap<String, MultiSheetConfig> sheets = new LinkedHashMap<>();
        sheets.put("First", new MultiSheetConfig(Row.class,
                () -> Collections.singletonList(new Row("Alice"))));
        sheets.put("Second", new MultiSheetConfig(Row.class,
                () -> Collections.singletonList(new Row("Bob"))));
        TrackingResponse response = new TrackingResponse();
        new ExcelMultiClassExport() { }.run(response, sheets, "report");
        assertTrue(response.output.closed);
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(response.output.bytes.toByteArray()))) {
            assertEquals(2, workbook.getNumberOfSheets());
            assertEquals("First", workbook.getSheetName(0));
            assertEquals("Second", workbook.getSheetName(1));
            assertEquals("Bob", workbook.getSheetAt(1).getRow(1).getCell(0).getStringCellValue());
        }
    }

    @Test
    void readsGeneratedWorkbookAndPreservesExistingInputClosure() throws IOException {
        ExcelClassExport export = () -> Arrays.asList(new Row("Alice"), new Row("Bob"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        export.run(response, Row.class, "report");
        TrackingInput input = new TrackingInput(response.getContentAsByteArray());
        List<Row> rows = ExcelClassRead.read(Row.class, input);
        assertEquals(Arrays.asList("Alice", "Bob"), Arrays.asList(rows.get(0).getName(), rows.get(1).getName()));
        assertTrue(input.closed);
    }

    @Test
    void fillsGeneratedTemplateWithExistingInputClosure() throws IOException {
        TrackingInput input = new TrackingInput(fillTemplate());
        MockHttpServletResponse response = new MockHttpServletResponse();
        ExcelFillExport export = new ExcelFillExport() {
            @Override
            public Object getData() {
                return Collections.singletonMap("name", "Alice");
            }
        };
        export.run(response, input, "report");
        try (XSSFWorkbook workbook = workbook(response)) {
            assertEquals("Alice", workbook.getSheetAt(0).getRow(0).getCell(0).getStringCellValue());
        }
        assertTrue(input.closed);
    }

    @Test
    void listFillOverloadStillSwallowsCallbackFailureAndFinishesWriter() throws IOException {
        TrackingResponse response = new TrackingResponse();
        ExcelFillExport export = new ExcelFillExport() {
            @Override
            public List<?> getListData() {
                throw new IllegalStateException("list failed");
            }
        };
        assertDoesNotThrow(() -> export.run(response, new ByteArrayInputStream(fillTemplate()), "report", 0));
        assertTrue(response.output.closed);
    }

    @Test
    void classExporterHeaderHookMatchesTheSharedHeaderUtility() throws IOException {
        ExcelClassExport export = Collections::emptyList;
        MockHttpServletResponse actual = new MockHttpServletResponse();
        MockHttpServletResponse expected = new MockHttpServletResponse();
        export.setRes(actual, "report name");
        Util.setRes(expected, "report name");
        assertEquals(expected.getContentType(), actual.getContentType());
        assertEquals(expected.getHeader("Content-Disposition"), actual.getHeader("Content-Disposition"));
    }

    private static byte[] fillTemplate() throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            workbook.createSheet("Template").createRow(0).createCell(0).setCellValue("{name}");
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            workbook.write(output);
            return output.toByteArray();
        }
    }

    @Test
    void finishesMultiSheetWriterWhenContentSupplierFails() {
        IllegalStateException failure = new IllegalStateException("content failed");
        LinkedHashMap<String, MultiSheetConfig> sheets = new LinkedHashMap<>();
        sheets.put("First", new MultiSheetConfig(Row.class, () -> {
            throw failure;
        }));
        TrackingResponse response = new TrackingResponse();
        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> new ExcelMultiClassExport() { }.run(response, sheets, "report")));
        assertTrue(response.output.closed, "Writer must release its output on supplier failure");
    }

    @Test
    void preservesSupplierFailureWhenWriterCleanupAlsoFails() {
        IllegalStateException failure = new IllegalStateException("content failed");
        IOException closeFailure = new IOException("close failed");
        LinkedHashMap<String, MultiSheetConfig> sheets = new LinkedHashMap<>();
        sheets.put("First", new MultiSheetConfig(Row.class, () -> {
            throw failure;
        }));
        TrackingResponse response = new TrackingResponse();
        response.output.closeFailure = closeFailure;
        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> new ExcelMultiClassExport() { }.run(response, sheets, "report")));
        assertTrue(response.output.closed);
        assertEquals(1, failure.getSuppressed().length);
    }

    private static XSSFWorkbook workbook(MockHttpServletResponse response) throws IOException {
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", response.getContentType());
        return new XSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()));
    }

    public static class Row {
        @ExcelProperty("Name")
        private String name;

        public Row() {
        }

        Row(String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }
    }

    private static class TrackingResponse extends MockHttpServletResponse {
        final TrackingOutput output = new TrackingOutput();

        @Override
        public ServletOutputStream getOutputStream() {
            return output;
        }
    }

    private static class TrackingOutput extends ServletOutputStream {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        boolean closed;
        IOException closeFailure;

        @Override
        public void write(int value) {
            bytes.write(value);
        }

        @Override
        public void close() throws IOException {
            closed = true;
            if (closeFailure != null) {
                throw closeFailure;
            }
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setWriteListener(WriteListener listener) {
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
