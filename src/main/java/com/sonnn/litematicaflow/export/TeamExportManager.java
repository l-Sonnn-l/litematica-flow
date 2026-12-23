package com.sonnn.litematicaflow.export;

import java.awt.Desktop;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.sonnn.litematicaflow.config.FlowConfig;
import com.sonnn.litematicaflow.hud.LayerMaterialTracker;

/**
 * Pure-Java OOXML (.xlsx) team material sheet exporter — strictly TWO modes only:
 * 1. Excel (.xlsx): ready sheet with player name selector, "Собираю / Собрал" status dropdown,
 *    and "Кто что собрал" summary table using live COUNTIFS / SUMIFS formulas.
 * 2. Google Sheets: identical clean .xlsx workbook compatible with Google Sheets import,
 *    and opens https://sheets.new (zero network requests sent by the mod).
 */
public final class TeamExportManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("LitematicaFlow-Export");
    private static final URI SHEETS_NEW_URI = URI.create("https://sheets.new");
    private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

    public enum ExportTarget {
        EXCEL,
        GOOGLE_SHEETS
    }

    private TeamExportManager() {}

    public static Path exportDir() {
        return FabricLoader.getInstance().getConfigDir().resolve("litematicaflow").resolve("exports");
    }

    public static Path exportCurrentMaterials(Minecraft mc, ExportTarget target) {
        LayerMaterialTracker tracker = LayerMaterialTracker.getInstance();
        tracker.forceRecomputeNow(mc);
        List<LayerMaterialTracker.MaterialEntry> entries = tracker.getEntries().stream()
                .filter(e -> e.missingInLayer() > 0)
                .toList();

        if (entries.isEmpty()) {
            entries = tracker.getEntries();
        }

        String tag = (target == ExportTarget.GOOGLE_SHEETS) ? "gsheets" : "excel";
        String fileName = "litematica_flow_" + tag + "_" + LocalDateTime.now().format(FILE_TS) + ".xlsx";
        Path outDir = exportDir();
        Path file = outDir.resolve(fileName);

        try {
            Files.createDirectories(outDir);
            List<String> roster = FlowConfig.get().teamRoster;
            String sheetTitle = "Litematica Flow — " + tracker.getLayerSummaryLabel();
            writeXlsx(file, sheetTitle, entries, roster);

            if (target == ExportTarget.GOOGLE_SHEETS) {
                openSheetsNew();
                if (mc.player != null) {
                    mc.player.sendSystemMessage(Component.translatable("litematicaflow.msg.export_gsheets", file.toString()));
                }
            } else {
                if (mc.player != null) {
                    mc.player.sendSystemMessage(Component.translatable("litematicaflow.msg.export_excel", file.toString()));
                }
            }
            return file;
        } catch (IOException e) {
            LOGGER.error("Failed to export team sheet: {}", e.getMessage());
            if (mc.player != null) {
                mc.player.sendSystemMessage(Component.translatable("litematicaflow.msg.export_failed", e.getMessage()));
            }
            return null;
        }
    }

    private static void openSheetsNew() {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(SHEETS_NEW_URI);
                return;
            }
        } catch (Throwable ignored) {}
        try {
            String os = System.getProperty("os.name", "").toLowerCase();
            if (os.contains("win")) {
                new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", SHEETS_NEW_URI.toString()).start();
            } else if (os.contains("mac")) {
                new ProcessBuilder("open", SHEETS_NEW_URI.toString()).start();
            } else {
                new ProcessBuilder("xdg-open", SHEETS_NEW_URI.toString()).start();
            }
        } catch (Throwable t) {
            LOGGER.warn("Could not open browser for sheets.new: {}", t.getMessage());
        }
    }

    private static void writeXlsx(
            Path target,
            String title,
            List<LayerMaterialTracker.MaterialEntry> entries,
            List<String> roster) throws IOException {
        try (OutputStream fos = Files.newOutputStream(target);
             ZipOutputStream zip = new ZipOutputStream(fos, StandardCharsets.UTF_8)) {
            put(zip, "[Content_Types].xml", CONTENT_TYPES_XML);
            put(zip, "_rels/.rels", ROOT_RELS_XML);
            put(zip, "xl/workbook.xml", WORKBOOK_XML);
            put(zip, "xl/_rels/workbook.xml.rels", WORKBOOK_RELS_XML);
            put(zip, "xl/styles.xml", STYLES_XML);
            put(zip, "xl/worksheets/sheet1.xml", buildSheetXml(title, entries, roster));
        }
    }

    private static String buildSheetXml(
            String title,
            List<LayerMaterialTracker.MaterialEntry> entries,
            List<String> roster) {
        int dataStartRow = 3;
        int dataCount = Math.max(1, entries.size());
        int dataEndRow = dataStartRow + dataCount - 1;

        int nickSlots = Math.max(12, roster.size() + 6);
        int nickStartRow = 4;
        int nickEndRow = nickStartRow + nickSlots - 1;
        int statusLegendStart = nickEndRow + 3; // two rows: Собираю, Собрал
        int statusLegendEnd = statusLegendStart + 1;

        StringBuilder sb = new StringBuilder(16384);
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n");
        sb.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">");

        // Column widths
        sb.append("<cols>");
        sb.append("<col min=\"1\" max=\"1\" width=\"5\" customWidth=\"1\"/>");   // A: #
        sb.append("<col min=\"2\" max=\"2\" width=\"34\" customWidth=\"1\"/>");  // B: Block
        sb.append("<col min=\"3\" max=\"3\" width=\"12\" customWidth=\"1\"/>");  // C: Needed
        sb.append("<col min=\"4\" max=\"4\" width=\"12\" customWidth=\"1\"/>");  // D: Stacks
        sb.append("<col min=\"5\" max=\"5\" width=\"12\" customWidth=\"1\"/>");  // E: Shulkers
        sb.append("<col min=\"6\" max=\"6\" width=\"20\" customWidth=\"1\"/>");  // F: Collector
        sb.append("<col min=\"7\" max=\"7\" width=\"16\" customWidth=\"1\"/>");  // G: Status
        sb.append("<col min=\"8\" max=\"8\" width=\"4\" customWidth=\"1\"/>");   // H: Spacer
        sb.append("<col min=\"9\" max=\"9\" width=\"22\" customWidth=\"1\"/>");  // I: Player Roster
        sb.append("<col min=\"10\" max=\"10\" width=\"4\" customWidth=\"1\"/>"); // J: Spacer
        sb.append("<col min=\"11\" max=\"11\" width=\"22\" customWidth=\"1\"/>");// K: Summary Player
        sb.append("<col min=\"12\" max=\"12\" width=\"12\" customWidth=\"1\"/>");// L: Claimed items
        sb.append("<col min=\"13\" max=\"13\" width=\"14\" customWidth=\"1\"/>");// M: Done blocks
        sb.append("<col min=\"14\" max=\"14\" width=\"14\" customWidth=\"1\"/>");// N: Done items
        sb.append("</cols>");

        sb.append("<sheetData>");

        // Row 1: Title
        sb.append("<row r=\"1\" ht=\"24\" customHeight=\"1\">");
        strCell(sb, "A1", title, 1);
        strCell(sb, "I1", "Игроки (впишите ники)", 1);
        strCell(sb, "K1", "Кто что собрал", 1);
        sb.append("</row>");

        // Row 2: Headers
        sb.append("<row r=\"2\" ht=\"20\" customHeight=\"1\">");
        strCell(sb, "A2", "#", 2);
        strCell(sb, "B2", "Блок", 2);
        strCell(sb, "C2", "Нужно", 2);
        strCell(sb, "D2", "Стаки", 2);
        strCell(sb, "E2", "Шалкеры", 2);
        strCell(sb, "F2", "Кто собирает", 2);
        strCell(sb, "G2", "Статус", 2);
        strCell(sb, "I2", "Ник игрока", 2);
        strCell(sb, "K2", "Игрок", 2);
        strCell(sb, "L2", "Позиций", 2);
        strCell(sb, "M2", "Блоков (готово)", 2);
        strCell(sb, "N2", "Позиций (готово)", 2);
        sb.append("</row>");

        int maxRow = Math.max(dataEndRow, statusLegendEnd);
        for (int r = 3; r <= maxRow; r++) {
            sb.append("<row r=\"").append(r).append("\" ht=\"18\" customHeight=\"1\">");

            // Material rows (A..G)
            int idx = r - dataStartRow;
            if (idx >= 0 && idx < entries.size()) {
                LayerMaterialTracker.MaterialEntry e = entries.get(idx);
                int count = Math.max(0, e.missingInLayer() > 0 ? e.missingInLayer() : e.totalInLayer());
                String name = e.icon().getHoverName().getString();
                int st = (idx % 2 == 0) ? 3 : 4;

                numCell(sb, "A" + r, idx + 1, st);
                strCell(sb, "B" + r, name, st);
                numCell(sb, "C" + r, count, st);
                formulaNumCell(sb, "D" + r, "ROUNDUP(C" + r + "/64,1)", st);
                formulaNumCell(sb, "E" + r, "ROUND(C" + r + "/1728,2)", st);
                strCell(sb, "F" + r, "", 5);
                strCell(sb, "G" + r, "", 5);
            }

            // Roster column (I) & summary table (K..N)
            if (r >= nickStartRow && r <= nickEndRow) {
                int pIdx = r - nickStartRow;
                String nick = pIdx < roster.size() ? roster.get(pIdx) : "";
                strCell(sb, "I" + r, nick, 5);

                // K..N live formulas linked to I{r}
                formulaStrCell(sb, "K" + r, "I" + r, 3);
                formulaNumCell(sb, "L" + r,
                        "IF(K" + r + "=\"\",\"\",COUNTIF($F$" + dataStartRow + ":$F$" + dataEndRow + ",K" + r + "))", 3);
                formulaNumCell(sb, "M" + r,
                        "IF(K" + r + "=\"\",\"\",SUMIFS($C$" + dataStartRow + ":$C$" + dataEndRow
                                + ",$F$" + dataStartRow + ":$F$" + dataEndRow + ",K" + r
                                + ",$G$" + dataStartRow + ":$G$" + dataEndRow + ",\"Собрал\"))", 3);
                formulaNumCell(sb, "N" + r,
                        "IF(K" + r + "=\"\",\"\",COUNTIFS($F$" + dataStartRow + ":$F$" + dataEndRow + ",K" + r
                                + ",$G$" + dataStartRow + ":$G$" + dataEndRow + ",\"Собрал\"))", 3);
            }

            // Status legend (used as range source for Google Sheets / Excel dropdown validation!)
            if (r == statusLegendStart - 1) {
                strCell(sb, "I" + r, "Статусы:", 2);
            } else if (r == statusLegendStart) {
                strCell(sb, "I" + r, "Собираю", 3);
            } else if (r == statusLegendEnd) {
                strCell(sb, "I" + r, "Собрал", 3);
            }

            sb.append("</row>");
        }

        sb.append("</sheetData>");

        // Dropdown Data Validations pointing to in-sheet ranges (works in BOTH Excel AND Google Sheets!)
        sb.append("<dataValidations count=\"2\">");
        sb.append("<dataValidation type=\"list\" allowBlank=\"1\" showInputMessage=\"1\" showErrorMessage=\"1\" sqref=\"F")
                .append(dataStartRow).append(":F").append(dataEndRow).append("\">");
        sb.append("<formula1>$I$").append(nickStartRow).append(":$I$").append(nickEndRow).append("</formula1>");
        sb.append("</dataValidation>");

        sb.append("<dataValidation type=\"list\" allowBlank=\"1\" showInputMessage=\"1\" showErrorMessage=\"1\" sqref=\"G")
                .append(dataStartRow).append(":G").append(dataEndRow).append("\">");
        sb.append("<formula1>$I$").append(statusLegendStart).append(":$I$").append(statusLegendEnd).append("</formula1>");
        sb.append("</dataValidation>");
        sb.append("</dataValidations>");

        sb.append("</worksheet>");
        return sb.toString();
    }

    private static void strCell(StringBuilder sb, String ref, String value, int style) {
        sb.append("<c r=\"").append(ref).append("\" t=\"inlineStr\" s=\"").append(style).append("\"><is><t xml:space=\"preserve\">")
                .append(esc(value)).append("</t></is></c>");
    }

    private static void numCell(StringBuilder sb, String ref, int value, int style) {
        sb.append("<c r=\"").append(ref).append("\" s=\"").append(style).append("\"><v>").append(value).append("</v></c>");
    }

    private static void formulaNumCell(StringBuilder sb, String ref, String formula, int style) {
        sb.append("<c r=\"").append(ref).append("\" s=\"").append(style).append("\"><f>").append(esc(formula)).append("</f></c>");
    }

    private static void formulaStrCell(StringBuilder sb, String ref, String formula, int style) {
        sb.append("<c r=\"").append(ref).append("\" t=\"str\" s=\"").append(style).append("\"><f>").append(esc(formula)).append("</f></c>");
    }

    private static String esc(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static void put(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static final String CONTENT_TYPES_XML = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
              <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
              <Default Extension="xml" ContentType="application/xml"/>
              <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
              <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
              <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
            </Types>
            """;

    private static final String ROOT_RELS_XML = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
            </Relationships>
            """;

    private static final String WORKBOOK_XML = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <sheets>
                <sheet name="Litematica Flow" sheetId="1" r:id="rId1"/>
              </sheets>
              <calcPr fullCalcOnLoad="1"/>
            </workbook>
            """;

    private static final String WORKBOOK_RELS_XML = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
              <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
            </Relationships>
            """;

    private static final String STYLES_XML = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <fonts count="3">
                <font><sz val="10"/><name val="Calibri"/><color rgb="FF0F172A"/></font>
                <font><b/><sz val="12"/><name val="Calibri"/><color rgb="FFFFFFFF"/></font>
                <font><b/><sz val="10"/><name val="Calibri"/><color rgb="FFF8FAFC"/></font>
              </fonts>
              <fills count="6">
                <fill><patternFill patternType="none"/></fill>
                <fill><patternFill patternType="gray125"/></fill>
                <fill><patternFill patternType="solid"><fgColor rgb="FF0F172A"/></patternFill></fill>
                <fill><patternFill patternType="solid"><fgColor rgb="FF1E293B"/></patternFill></fill>
                <fill><patternFill patternType="solid"><fgColor rgb="FFF8FAFC"/></patternFill></fill>
                <fill><patternFill patternType="solid"><fgColor rgb="FFE2E8F0"/></patternFill></fill>
              </fills>
              <borders count="2">
                <border><left/><right/><top/><bottom/><diagonal/></border>
                <border>
                  <left style="thin"><color rgb="FFCBD5E1"/></left>
                  <right style="thin"><color rgb="FFCBD5E1"/></right>
                  <top style="thin"><color rgb="FFCBD5E1"/></top>
                  <bottom style="thin"><color rgb="FFCBD5E1"/></bottom>
                  <diagonal/>
                </border>
              </borders>
              <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
              <cellXfs count="6">
                <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
                <xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/>
                <xf numFmtId="0" fontId="2" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/>
                <xf numFmtId="0" fontId="0" fillId="4" borderId="1" xfId="0" applyFill="1" applyBorder="1"/>
                <xf numFmtId="0" fontId="0" fillId="5" borderId="1" xfId="0" applyFill="1" applyBorder="1"/>
                <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1"/>
              </cellXfs>
            </styleSheet>
            """;
}
