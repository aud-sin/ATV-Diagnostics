package com.atvdiagnostics;

import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.awt.font.LineBreakMeasurer;
import java.awt.font.TextAttribute;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.text.AttributedString;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** Font geometry and native focus wiring checks using the shipped strings and design dimensions. */
public final class DashboardLayoutTest {
    private static final FontRenderContext CONTEXT = new FontRenderContext(null, true, true);
    private static Map<String, String> strings(String folder) throws Exception {
        NodeList nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(new File("app/res/" + folder + "/strings.xml")).getElementsByTagName("string");
        Map<String, String> values = new HashMap<>();
        for (int i = 0; i < nodes.getLength(); i++) {
            Element node = (Element) nodes.item(i);
            values.put(node.getAttribute("name"), node.getTextContent());
        }
        return values;
    }
    private static void fits(Font font, String label, int size, int width, int lines) {
        AttributedString attributed = new AttributedString(label);
        attributed.addAttribute(TextAttribute.FONT, font.deriveFont(Font.BOLD, (float) size));
        LineBreakMeasurer measure = new LineBreakMeasurer(attributed.getIterator(), CONTEXT);
        int count = 0;
        while (measure.getPosition() < label.length()) { measure.nextLayout(width); count++; }
        if (count > lines) throw new AssertionError(label + " needs " + count + " lines, available " + lines);
    }
    private static void check(Font font, Map<String, String> labels) {
        fits(font, labels.get("service"), 34, 682, 1);
        fits(font, labels.get("hud"), 34, 682, 1);
        fits(font, labels.get("service_desc"), 23, 682, 2);
        fits(font, labels.get("hud_desc"), 23, 682, 2);
        fits(font, labels.get("key_status"), 25, 520, 1);
        fits(font, labels.get("cdn_geoip"), 26, 650, 1);
        fits(font, labels.get("cdn_geoip_desc"), 22, 650, 2);
        fits(font, labels.get("diagnostic_logs"), 26, 730, 1);
        fits(font, labels.get("diagnostic_logs_desc"), 22, 730, 1);
        fits(font, labels.get("sessions"), 32, 342, 1);
        fits(font, labels.get("sessions_desc"), 23, 342, 3);
        fits(font, labels.get("record_optional"), 22, 426, 3);
        fits(font, labels.get("start_recording"), 25, 390, 1);
        fits(font, labels.get("saved_logs"), 34, 345, 1);
        fits(font, labels.get("clear_selection"), 22, 208, 1);
        fits(font, labels.get("export_selected"), 22, 200, 1);
        fits(font, labels.get("delete_selected"), 22, 188, 1);
        fits(font, labels.get("done"), 24, 152, 1);
        String longName = labels.get("diagnostic_logs").repeat(15);
        if (font.deriveFont(26f).getStringBounds(longName, CONTEXT).getWidth() <= 810)
            throw new AssertionError("Long name must exercise ellipsis");
    }
    private static void sourceContains(String source, String text) {
        if (!source.contains(text)) throw new AssertionError("Missing native wiring: " + text);
    }
    public static void main(String[] args) throws Exception {
        Font latin = Font.createFont(Font.TRUETYPE_FONT, new File(args[0]));
        Font chinese = null;
        for (Font font : Font.createFonts(new File(args[1]))) {
            if (font.getFontName(Locale.ROOT).contains("CJK SC")) { chinese = font; break; }
        }
        if (chinese == null) throw new AssertionError("Simplified Chinese font missing");
        Map<String, String> en = strings("values"), zh = strings("values-zh-rCN");
        if (!en.keySet().equals(zh.keySet())) throw new AssertionError("Translation keys mismatch");
        if (!"HUD remote shortcut".equals(en.get("key_status")) || !"屏显键控制 HUD".equals(zh.get("key_status")))
            throw new AssertionError("HUD shortcut wording mismatch");
        check(latin, en); check(chinese, zh);
        String source = Files.readString(Paths.get("app/src/com/atvdiagnostics/DashboardView.java"));
        sourceContains(source, "view.setFocusable(enabled)");
        sourceContains(source, "hud.setChecked(controls.hudPreference)");
        sourceContains(source, "enabled(hud, controls.hudControl)");
        sourceContains(source, "service.setNextFocusRightId(id(hud.isEnabled() ? hud : null))");
        sourceContains(source, "record.setNextFocusRightId(id(first != null ? first : header))");
        sourceContains(source, "control.setNextFocusDownId(id(first != null ? first : rightFooter))");
        sourceContains(source, "row.setNextFocusUpId(previous.getId())");
        sourceContains(source, "name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END)");
        sourceContains(source, "summary.setSingleLine(true); summary.setEllipsize(TextUtils.TruncateAt.END)");
        System.out.println("DashboardLayoutTest passed: bilingual resource widths, ellipsis and native focus wiring");
    }
}
