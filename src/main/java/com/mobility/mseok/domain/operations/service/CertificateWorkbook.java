
package com.mobility.mseok.domain.operations.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class CertificateWorkbook {

    private static final String SPREADSHEET = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    private static final String RELATIONSHIPS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String PACKAGE_RELATIONSHIPS = "http://schemas.openxmlformats.org/package/2006/relationships";
    private static final List<String> COLUMNS = List.of("visitId", "plateNumber", "vehicleType", "issuedAt",
            "certificateNo", "status");
    private static final List<String> TITLES = List.of("방문 번호", "차량번호", "차량 유형", "발급 시각", "필증 번호", "상태");

    private CertificateWorkbook() {
    }

    public static byte[] write(List<Map<String, Object>> rows) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            entry(zip, "[Content_Types].xml", """
                    <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                    <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                    <Default Extension="xml" ContentType="application/xml"/>
                    <Override PartName="/xl/workbook.xml"
                        ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
                    <Override PartName="/xl/worksheets/sheet1.xml"
                        ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                    </Types>
                    """);
            entry(zip, "_rels/.rels", relationship("officeDocument", "xl/workbook.xml"));
            entry(zip, "xl/_rels/workbook.xml.rels", relationship("worksheet", "worksheets/sheet1.xml"));
            entry(zip, "xl/workbook.xml", """
                    <workbook xmlns="%s" xmlns:r="%s">
                    <sheets><sheet name="소독필증" sheetId="1" r:id="rId1"/></sheets></workbook>
                    """.formatted(SPREADSHEET, RELATIONSHIPS));
            zip.putNextEntry(new ZipEntry("xl/worksheets/sheet1.xml"));
            xml(zip, "<worksheet xmlns=\"" + SPREADSHEET + "\"><sheetData>");
            writeRow(zip, TITLES);
            for (Map<String, Object> row : rows) {
                writeRow(zip, COLUMNS.stream().map(key -> Objects.toString(row.get(key), "")).toList());
            }
            xml(zip, "</sheetData></worksheet>");
            zip.closeEntry();
        } catch (IOException exception) {
            throw new UncheckedIOException("소독필증 엑셀 생성 실패", exception);
        }
        return bytes.toByteArray();
    }

    private static void writeRow(ZipOutputStream zip, List<String> cells) throws IOException {
        StringBuilder row = new StringBuilder("<row>");
        for (String value : cells) {
            row.append("<c t=\"inlineStr\"><is><t xml:space=\"preserve\">").append(escaped(value))
                    .append("</t></is></c>");
        }
        xml(zip, row.append("</row>").toString());
    }

    private static String escaped(String value) {
        return value.replaceAll("[^\\x09\\x0A\\x0D\\x20-\\uD7FF\\uE000-\\uFFFD\\x{10000}-\\x{10FFFF}]", "")
                .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String relationship(String type, String target) {
        return """
                <Relationships xmlns="%s">
                <Relationship Id="rId1" Type="%s/%s" Target="%s"/></Relationships>
                """.formatted(PACKAGE_RELATIONSHIPS, RELATIONSHIPS, type, target);
    }

    private static void entry(ZipOutputStream zip, String name, String value) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        xml(zip, value);
        zip.closeEntry();
    }

    private static void xml(ZipOutputStream zip, String value) throws IOException {
        zip.write(value.getBytes(StandardCharsets.UTF_8));
    }
}
