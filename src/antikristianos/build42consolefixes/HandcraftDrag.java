package antikristianos.build42consolefixes;

import java.util.ArrayList;
import java.util.Arrays;
import se.krka.kahlua.vm.JavaFunction;
import se.krka.kahlua.vm.LuaCallFrame;
import zombie.core.SpriteRenderer;
import zombie.core.Styles.Style;
import zombie.core.sprite.GenericSpriteRenderState;
import zombie.core.textures.TextureDraw;
import zombie.ui.UIElement;

/** Window-local, game-thread-only copy of one completed UI draw span. No GPU readback,
 * no references to live sprite slots, no callbacks or deferred draws in a replay. */
final class HandcraftDrag implements JavaFunction {
    private static final int LIMIT = 16384;
    private final ArrayList<UIElement> suspended = new ArrayList<>();
    private TextureDraw[] commands = new TextureDraw[0];
    private Style[] styles = new Style[0];
    private GenericSpriteRenderState recording;
    private int first, count;
    private float left, top;
    private boolean moving;
    private String fallback = "no-frame";

    static GenericSpriteRenderState current() {
        var renderer = SpriteRenderer.instance;
        if (renderer == null) return null;
        var state = renderer.getPopulatingState();
        return state == null ? null : state.getActiveState();
    }

    void begin(GenericSpriteRenderState state, float x, float y) {
        recording = state;
        first = state == null ? -1 : state.numSprites;
        left = x;
        top = y;
    }

    void finish(GenericSpriteRenderState state) {
        int oldSize = count;
        count = 0;
        fallback = "state-changed";
        if (state != null && state == recording && first >= 0) {
            int length = state.numSprites - first;
            fallback = length <= 0 ? "empty" : "too-large";
            if (length > 0 && length <= LIMIT && safe(state, length)) {
                fallback = "none";
                if (commands.length < length) {
                    int capacity = Math.min(LIMIT, length + 128);
                    commands = Arrays.copyOf(commands, capacity);
                    styles = Arrays.copyOf(styles, capacity);
                }
                for (int i = 0; i < length; ++i) {
                    if (commands[i] == null) commands[i] = new TextureDraw();
                    copy(state.sprite[first + i], commands[i], 0, 0);
                    styles[i] = state.style[first + i];
                }
                count = length;
            }
        }
        recording = null;
        for (int i = count; i < oldSize; ++i) {
            styles[i] = null;
            commands[i].reset();
        }
    }

    private boolean safe(GenericSpriteRenderState state, int length) {
        for (int i = first; i < first + length; ++i) {
            TextureDraw d = state.sprite[i];
            if (d == null || d.type == null) return reject("no-command");
            if (d.drawer != null || d.probe != null || d.future != null || d.imDrawData != null)
                return reject("callback-" + d.type.name());
            switch (d.type) {
                case glDraw -> {
                    if (d.tex1 != null || d.tex2 != null || d.useAttribArray != -1)
                        return reject("extra-texture-or-attributes");
                }
                case glStencilFunc, glStencilOp, glStencilMask, glAlphaFunc, glEnable, glDisable,
                        glColorMask, glBlendFunc, glBlendEquation, glBlendFuncSeparate,
                        glDepthMask, glDepthFunc, glIgnoreStyles -> { }
                case glClear -> {
                    // The outermost UIElement.clearStencilRect clears depth AND stencil
                    // in 42.23. Never accept color clears or arbitrary GL bitfields.
                    if (d.a != 0x400 && d.a != 0x500) return reject("glClear-" + d.a);
                }
                case StartShader -> { if (d.a != 0) return reject("active-shader"); }
                default -> { return reject(d.type.name()); }
            }
        }
        return true;
    }

    private boolean reject(String reason) {
        fallback = reason;
        return false;
    }

    private static void copy(TextureDraw src, TextureDraw dst, float dx, float dy) {
        dst.reset();
        dst.type = src.type;
        dst.a = src.a;
        dst.b = src.b;
        dst.c = src.c;
        dst.d = src.d;
        dst.f1 = src.f1;
        // TextureDraw.glColorMask stores the alpha write flag in x0, not d.
        // Keep it unchanged in both copies. Only vertices receive the drag offset.
        if (src.type == TextureDraw.Type.glColorMask) dst.x0 = src.x0;
        if (src.type != TextureDraw.Type.glDraw) return;
        dst.tex = src.tex;
        dst.flipped = src.flipped;
        dst.singleCol = src.singleCol;
        dst.col0 = src.col0; dst.col1 = src.col1; dst.col2 = src.col2; dst.col3 = src.col3;
        dst.u0 = src.u0; dst.u1 = src.u1; dst.u2 = src.u2; dst.u3 = src.u3;
        dst.v0 = src.v0; dst.v1 = src.v1; dst.v2 = src.v2; dst.v3 = src.v3;
        dst.x0 = src.x0 + dx; dst.x1 = src.x1 + dx; dst.x2 = src.x2 + dx; dst.x3 = src.x3 + dx;
        dst.y0 = src.y0 + dy; dst.y1 = src.y1 + dy; dst.y2 = src.y2 + dy; dst.y3 = src.y3 + dy;
        dst.z = src.z;
        dst.chunkDepth = src.chunkDepth;
    }

    boolean replay(GenericSpriteRenderState target, float x, float y) {
        if (!moving || count == 0) return false;
        if (target == null || recording != null) return reject("unfinished-frame");
        int offset = target.numSprites;
        try {
            for (int i = 0; i < count; ++i) {
                target.CheckSpriteSlots();
                copy(commands[i], target.sprite[offset + i], x - left, y - top);
                target.style[offset + i] = styles[i];
                target.numSprites++;
            }
            return true;
        } catch (RuntimeException ex) {
            target.numSprites = offset;
            count = 0;
            return reject("replay-failed");
        }
    }

    void pause(UIElement owner) {
        if (moving) return;
        moving = true;
        for (var child : owner.getControls()) {
            if (child.isEnabled()) {
                suspended.add(child);
                child.setEnabled(false);
            }
        }
    }

    void resume() {
        for (var child : suspended) child.setEnabled(true);
        suspended.clear();
        moving = false;
    }

    @Override public int call(LuaCallFrame frame, int n) {
        if (n < 1 || !(frame.get(0) instanceof String op)) return 0;
        if ("resume".equals(op)) { resume(); return 0; }
        if ("reason".equals(op)) return frame.push(fallback);
        if (n < 2 || !(frame.get(1) instanceof UIElement owner)) return 0;
        switch (op) {
            case "pause" -> { pause(owner); return frame.push(true); }
            case "begin" -> begin(current(), owner.getAbsoluteX().floatValue(), owner.getAbsoluteY().floatValue());
            case "finish" -> finish(current());
            case "replay" -> { return frame.push(replay(current(), owner.getAbsoluteX().floatValue(),
                    owner.getAbsoluteY().floatValue())); }
            default -> { }
        }
        return 0;
    }
}
