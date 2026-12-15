package dev.riichistyle.inject;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import dev.riichistyle.manager.TablePolicy;

/**
 * Tile-head discard hints plus action-button hints (自摸/立直/吃碰杠/跳过)
 * in the same cat-crest chip style as the 雀魂 assistant. Coordinates come
 * from the game's own Unity cameras via riichi_auto_coords.json; nothing here
 * guesses tile/button pixels from screenshots.
 */
final class TileHintOverlay {
    private static final float BADGE_WIDTH_TO_TILE_PITCH = 0.94f;
    private static final float HAND_CARD_ASPECT = 1.36f;
    private static final float FALLBACK_PITCH_OF_WIDTH = 0.05f;
    private static final int MAX_HINTS = 4;
    private static final int MAX_COORD_BYTES = 65536;

    private final Context context;
    private final FrameLayout layer;
    private final File coordsFile;
    private final List<CatHintView> badges = new ArrayList<CatHintView>();
    private String lastSignature = "";
    private int hintPitchWidth;
    private int hintPitchHeight;

    TileHintOverlay(Context context, FrameLayout overlord, File coordsFile) {
        this.context = context;
        this.coordsFile = coordsFile;
        layer = new FrameLayout(context);
        layer.setClickable(false);
        layer.setFocusable(false);
        layer.setWillNotDraw(true);
        layer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -1);
        lp.gravity = Gravity.TOP | Gravity.START;
        overlord.addView(layer, 0, lp);
    }

    void hide() {
        if (badges.isEmpty() && lastSignature.isEmpty()) return;
        layer.removeAllViews();
        badges.clear();
        lastSignature = "";
    }

    /** Update hints from model recommendations, action hints and the latest Lua coordinate file. */
    void update(List<TablePolicy.Recommendation> recommendations,
                List<TablePolicy.ActionHint> actionHints) {
        boolean hasRecs = recommendations != null && !recommendations.isEmpty();
        boolean hasActions = actionHints != null && !actionHints.isEmpty();
        if (!hasRecs && !hasActions) { hide(); return; }
        int width = layer.getWidth(), height = layer.getHeight();
        if (width <= 0 || height <= 0) { hide(); return; }
        String raw = readCoords();
        if (raw == null || raw.isEmpty()) { hide(); return; }
        JSONObject payload;
        try { payload = new JSONObject(raw); }
        catch (Exception error) { hide(); return; }
        List<Coord> tiles = parseCoords(payload.optJSONArray("coords"));
        List<ActionCoord> buttons = parseActions(payload.optJSONArray("actions"));

        String signature = signature(recommendations, actionHints, tiles, buttons, width, height);
        if (signature.equals(lastSignature) && width == hintPitchWidth && height == hintPitchHeight) return;
        lastSignature = signature;
        hintPitchWidth = width;
        hintPitchHeight = height;
        layer.removeAllViews();
        badges.clear();

        float pitchPx = pitchPx(tiles, width);
        float badgeSize = Math.max(8f, pitchPx * BADGE_WIDTH_TO_TILE_PITCH);
        if (badgeSize > width * 0.12f) badgeSize = width * 0.12f;
        int badgePx = Math.max(1, Math.round(badgeSize));
        float gap = Math.max(1f, badgePx * 0.035f);

        if (hasRecs && !tiles.isEmpty()) {
            float cardHeight = pitchPx * HAND_CARD_ASPECT;
            boolean[] used = new boolean[tiles.size()];
            int rank = 0;
            for (TablePolicy.Recommendation rec : recommendations) {
                if (badges.size() >= MAX_HINTS) break;
                int rawFlag = Unattended.rawFlag(rec.face);
                if (rawFlag == 0) continue;
                int match = pick(tiles, used, rawFlag, rec.tsumogiri);
                if (match < 0) continue;
                used[match] = true;
                Coord coord = tiles.get(match);
                float centerX = coord.nx * width;
                float anchorY = coord.ny * height;
                float tileTop = anchorY - cardHeight * 0.5f;
                float top = tileTop - badgePx - gap;
                if (top + badgePx > height) top = height - badgePx;
                if (top < 0) top = 0;
                float left = centerX - badgePx * 0.5f;
                if (left < 0) left = 0;
                if (left + badgePx > width) left = width - badgePx;
                double weight = rec.weight;
                boolean hasWeight = weight > 0.0 && !Double.isNaN(weight);
                String percent = hasWeight ? String.format(Locale.ROOT, "%.0f", weight) : "—";
                CatHintView badge = new CatHintView(context).bind("切", percent, rank, hasWeight);
                place(badge, Math.round(left), Math.round(top), badgePx);
                rank++;
            }
        }

        if (hasActions && !buttons.isEmpty()) {
            int rankOffset = 0;
            boolean[] usedButtons = new boolean[buttons.size()];
            for (TablePolicy.ActionHint hint : actionHints) {
                if (rankOffset >= 2) break;
                int match = pickAction(buttons, usedButtons, hint);
                if (match < 0) continue;
                usedButtons[match] = true;
                ActionCoord ac = buttons.get(match);
                float centerX = ac.nx * width;
                float buttonTop = ac.nyTop * height;
                float top = buttonTop - badgePx - gap * 2f;
                if (top + badgePx > height) top = height - badgePx;
                if (top < 0) top = 0;
                float left = centerX - badgePx * 0.5f;
                if (left < 0) left = 0;
                if (left + badgePx > width) left = width - badgePx;
                CatHintView badge = new CatHintView(context).bind(hint.label, "", hint.rank, true);
                place(badge, Math.round(left), Math.round(top), badgePx);
                rankOffset++;
            }
        }
        if (badges.isEmpty()) {
            layer.removeAllViews();
            lastSignature = "";
        }
    }

    private void place(CatHintView badge, int left, int top, int size) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = left;
        lp.topMargin = top;
        layer.addView(badge, lp);
        badges.add(badge);
    }

    private static String signature(List<TablePolicy.Recommendation> recommendations,
                                    List<TablePolicy.ActionHint> actionHints,
                                    List<Coord> tiles, List<ActionCoord> buttons,
                                    int width, int height) {
        StringBuilder out = new StringBuilder();
        out.append(width).append('x').append(height).append('|');
        if (recommendations != null) {
            for (TablePolicy.Recommendation rec : recommendations) {
                out.append(rec.face).append(':')
                        .append(String.format(Locale.ROOT, "%.1f", rec.weight)).append(':')
                        .append(rec.tsumogiri ? '1' : '0').append(',');
            }
        }
        out.append('|');
        if (actionHints != null) {
            for (TablePolicy.ActionHint hint : actionHints) {
                out.append(hint.idx).append('/').append(hint.alt).append(':')
                        .append(hint.label).append(':').append(hint.rank).append(',');
            }
        }
        out.append('|');
        for (Coord c : tiles) {
            out.append(c.flag).append('@')
                    .append(String.format(Locale.ROOT, "%.4f,%.4f", c.nx, c.ny))
                    .append(c.last ? "L" : "n").append(';');
        }
        out.append('|');
        for (ActionCoord b : buttons) {
            out.append(b.idx).append('@')
                    .append(String.format(Locale.ROOT, "%.4f,%.4f", b.nx, b.nyTop)).append(';');
        }
        return out.toString();
    }

    private static final class Coord {
        final int flag;
        final float nx, ny;
        final boolean last;
        Coord(int flag, float nx, float ny, boolean last) {
            this.flag = flag; this.nx = nx; this.ny = ny; this.last = last;
        }
    }

    private static final class ActionCoord {
        final int idx;
        final float nx, nyTop;
        ActionCoord(int idx, float nx, float nyTop) {
            this.idx = idx; this.nx = nx; this.nyTop = nyTop;
        }
    }

    private static List<Coord> parseCoords(JSONArray array) {
        List<Coord> out = new ArrayList<Coord>();
        if (array == null) return out;
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) continue;
            int flag = item.optInt("flag", 0);
            double nx = item.optDouble("nx", Double.NaN);
            double ny = item.optDouble("ny", Double.NaN);
            if (flag == 0 || !Double.isFinite(nx) || !Double.isFinite(ny)) continue;
            if (nx < -0.01 || nx > 1.01 || ny < -0.01 || ny > 1.01) continue;
            out.add(new Coord(flag, (float) nx, (float) ny, item.optBoolean("last", false)));
        }
        return out;
    }

    private static List<ActionCoord> parseActions(JSONArray array) {
        List<ActionCoord> out = new ArrayList<ActionCoord>();
        if (array == null) return out;
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) continue;
            int idx = item.optInt("idx", 0);
            double nx = item.optDouble("nx", Double.NaN);
            double ny = item.optDouble("ny", Double.NaN);
            if (idx <= 0 || !Double.isFinite(nx) || !Double.isFinite(ny)) continue;
            if (nx < -0.05 || nx > 1.05 || ny < -0.05 || ny > 1.05) continue;
            out.add(new ActionCoord(idx, (float) nx, (float) ny));
        }
        return out;
    }

    private static int pick(List<Coord> tiles, boolean[] used, int rawFlag, boolean tsumogiri) {
        int low = rawFlag & 0xFF;
        for (int pass = 0; pass < 2; pass++) {
            int fallback = -1;
            for (int i = 0; i < tiles.size(); i++) {
                if (used[i]) continue;
                Coord c = tiles.get(i);
                boolean matches = pass == 0 ? c.flag == rawFlag : (c.flag & 0xFF) == low;
                if (!matches) continue;
                if (tsumogiri == c.last) return i;
                if (fallback < 0) fallback = i;
            }
            if (fallback >= 0) return fallback;
        }
        return -1;
    }

    private static int pickAction(List<ActionCoord> buttons, boolean[] used,
                                  TablePolicy.ActionHint hint) {
        for (int i = 0; i < buttons.size(); i++) {
            if (!used[i] && buttons.get(i).idx == hint.idx) return i;
        }
        if (hint.alt > 0) {
            for (int i = 0; i < buttons.size(); i++) {
                if (!used[i] && buttons.get(i).idx == hint.alt) return i;
            }
        }
        return -1;
    }

    private static float pitchPx(List<Coord> tiles, int width) {
        if (tiles.size() < 2) return width * FALLBACK_PITCH_OF_WIDTH;
        List<Float> xs = new ArrayList<Float>();
        for (Coord c : tiles) xs.add(c.nx);
        Collections.sort(xs);
        List<Float> steps = new ArrayList<Float>();
        for (int i = 1; i < xs.size(); i++) {
            float d = xs.get(i) - xs.get(i - 1);
            if (d > 0.004f) steps.add(d);
        }
        if (steps.isEmpty()) return width * FALLBACK_PITCH_OF_WIDTH;
        Collections.sort(steps);
        float mid = steps.get(steps.size() / 2);
        float px = mid * width;
        float min = width * 0.015f, max = width * 0.14f;
        return Math.max(min, Math.min(max, px));
    }

    private String readCoords() {
        if (coordsFile == null || !coordsFile.isFile()) return null;
        FileInputStream in = null;
        try {
            in = new FileInputStream(coordsFile);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (out.size() + n > MAX_COORD_BYTES) return null;
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (Exception ignored) { }
        }
    }

    void close() {
        hide();
        if (layer.getParent() instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) layer.getParent()).removeView(layer);
        }
    }
}
