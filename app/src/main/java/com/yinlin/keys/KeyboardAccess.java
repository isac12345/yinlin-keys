package com.yinlin.keys;

import android.graphics.Rect;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;
import java.util.ArrayList;
import java.util.List;

/**
 * TalkBack support for the hand drawn keyboard: every key, strip item, emoji tab and visible emoji is a
 * virtual node. Explore by touch reads it, double tap or lifting the finger activates it.
 */
final class KeyboardAccess {
    private static final int KEY = 1000, STRIP = 2000, TAB = 3000, EMOJI = 4000;
    private static final String[] TAB_NAMES = {"Popular", "Smileys", "People", "Animals and nature", "Food",
            "Activities", "Travel", "Objects", "Symbols", "Flags"};

    private static final class Node {
        final int id;
        final String label;
        final Rect r;
        Node(int id, String label, Rect r) { this.id = id; this.label = label; this.r = r; }
    }

    private final CoreKeyboardView view;
    private final AccessibilityManager manager;
    private int hovered = -1;

    private final AccessibilityNodeProvider provider = new AccessibilityNodeProvider() {
        @Override public AccessibilityNodeInfo createAccessibilityNodeInfo(int id) { return info(id); }

        @Override public boolean performAction(int id, int action, Bundle args) {
            if (id == View.NO_ID) return view.performAccessibilityAction(action, args);
            if (action == AccessibilityNodeInfo.ACTION_CLICK) {
                click(id);
                return true;
            }
            if (action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) {
                send(id, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED);
                return true;
            }
            if (action == AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS) {
                send(id, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED);
                return true;
            }
            return false;
        }
    };

    KeyboardAccess(CoreKeyboardView view) {
        this.view = view;
        manager = (AccessibilityManager) view.getContext().getSystemService(android.content.Context.ACCESSIBILITY_SERVICE);
    }

    AccessibilityNodeProvider provider() { return provider; }

    boolean hover(MotionEvent e) {
        if (manager == null || !manager.isTouchExplorationEnabled()) return false;
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_HOVER_EXIT) {
            // Lifting the finger types the key that was last read.
            if (hovered >= 0 && e.getY() >= 0 && e.getY() < view.getHeight()) click(hovered);
            hovered = -1;
            return true;
        }
        int id = -1;
        for (Node n : nodes()) {
            if (n.r.contains((int) e.getX(), (int) e.getY())) {
                id = n.id;
                break;
            }
        }
        if (id != hovered) {
            if (hovered >= 0) send(hovered, AccessibilityEvent.TYPE_VIEW_HOVER_EXIT);
            hovered = id;
            if (id >= 0) send(id, AccessibilityEvent.TYPE_VIEW_HOVER_ENTER);
        }
        return true;
    }

    private List<Node> nodes() {
        List<Node> out = new ArrayList<>();
        CoreKeyGeometry g = view.geometry();
        for (int i = 0; i < g.cells.size(); i++) {
            CoreKeyGeometry.Cell c = g.cells.get(i);
            out.add(new Node(KEY + i, view.describeKey(c), new Rect((int) c.l, (int) c.t, (int) c.r, (int) c.b)));
        }
        if (view.emojiPanelOpen()) {
            float w = g.contentWidth / Native.EMOJI_TABS;
            for (int i = 0; i < Native.EMOJI_TABS; i++) {
                String name = TAB_NAMES[i] + (i == view.currentTab() ? ", selected" : "");
                out.add(new Node(TAB + i, name, new Rect((int) (g.contentLeft + i * w), 0,
                        (int) (g.contentLeft + (i + 1) * w), (int) g.stripHeight)));
            }
            for (int[] e : view.emojiShown()) {
                out.add(new Node(EMOJI + e[0], view.emojiAtIndex(e[0]), new Rect(e[1], e[2], e[3], e[4])));
            }
        } else {
            List<CoreKeyGeometry.Item> items = view.stripShown();
            for (int i = 0; i < items.size(); i++) {
                CoreKeyGeometry.Item it = items.get(i);
                out.add(new Node(STRIP + i, view.describeStrip(it),
                        new Rect((int) it.l, (int) it.t, (int) it.r, (int) it.b)));
            }
        }
        return out;
    }

    private Node find(int id) {
        for (Node n : nodes()) if (n.id == id) return n;
        return null;
    }

    private void click(int id) {
        CoreKeyGeometry g = view.geometry();
        if (id >= EMOJI) {
            view.accessEmoji(id - EMOJI);
        } else if (id >= TAB) {
            view.accessTab(id - TAB);
        } else if (id >= STRIP) {
            List<CoreKeyGeometry.Item> items = view.stripShown();
            if (id - STRIP < items.size()) view.accessStrip(items.get(id - STRIP));
        } else if (id >= KEY && id - KEY < g.cells.size()) {
            view.accessKey(g.cells.get(id - KEY));
        }
        send(id, AccessibilityEvent.TYPE_VIEW_CLICKED);
    }

    @SuppressWarnings("deprecation")
    private AccessibilityNodeInfo info(int id) {
        if (id == View.NO_ID) {
            AccessibilityNodeInfo host = AccessibilityNodeInfo.obtain(view);
            view.onInitializeAccessibilityNodeInfo(host);
            for (Node n : nodes()) host.addChild(view, n.id);
            return host;
        }
        Node n = find(id);
        if (n == null) return null;
        AccessibilityNodeInfo i = AccessibilityNodeInfo.obtain(view, id);
        i.setPackageName(view.getContext().getPackageName());
        i.setClassName("android.widget.Button");
        i.setContentDescription(n.label);
        i.setParent(view);
        Rect screen = new Rect(n.r);
        i.setBoundsInParent(n.r);
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        screen.offset(at[0], at[1]);
        i.setBoundsInScreen(screen);
        i.setEnabled(true);
        i.setClickable(true);
        i.setFocusable(true);
        i.setVisibleToUser(true);
        i.addAction(AccessibilityNodeInfo.ACTION_CLICK);
        i.addAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS);
        i.addAction(AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS);
        return i;
    }

    @SuppressWarnings("deprecation")
    private void send(int id, int type) {
        if (manager == null || !manager.isEnabled()) return;
        ViewParent parent = view.getParent();
        Node n = find(id);
        if (parent == null) return;
        AccessibilityEvent e = AccessibilityEvent.obtain(type);
        e.setPackageName(view.getContext().getPackageName());
        e.setClassName("android.widget.Button");
        e.setSource(view, id);
        if (n != null) e.setContentDescription(n.label);
        parent.requestSendAccessibilityEvent(view, e);
    }
}
