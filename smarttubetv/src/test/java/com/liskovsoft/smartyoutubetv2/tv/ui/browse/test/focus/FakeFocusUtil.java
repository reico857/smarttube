package com.liskovsoft.smartyoutubetv2.tv.ui.browse.test.focus;

import android.view.KeyEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class FakeFocusUtil {

    private FakeFocusUtil() {}

    public static FocusEventTracker createTracker(View root) {
        return new FocusEventTracker(root);
    }

    public static LayoutPassCounter createLayoutCounter(View root) {
        return new LayoutPassCounter(root);
    }

    public static ViewFocusSimulator createSimulator(View root) {
        return new ViewFocusSimulator(root);
    }

    public static DpadKeyEvent dPadDown() {
        return new DpadKeyEvent(KeyEvent.KEYCODE_DPAD_DOWN);
    }

    public static DpadKeyEvent dPadUp() {
        return new DpadKeyEvent(KeyEvent.KEYCODE_DPAD_UP);
    }

    public static DpadKeyEvent dPadLeft() {
        return new DpadKeyEvent(KeyEvent.KEYCODE_DPAD_LEFT);
    }

    public static DpadKeyEvent dPadRight() {
        return new DpadKeyEvent(KeyEvent.KEYCODE_DPAD_RIGHT);
    }

    public static final class DpadKeyEvent {
        final int keyCode;

        DpadKeyEvent(int keyCode) {
            this.keyCode = keyCode;
        }

        public KeyEvent asKeyDown() {
            return new KeyEvent(KeyEvent.ACTION_DOWN, keyCode);
        }

        public KeyEvent asKeyUp() {
            return new KeyEvent(KeyEvent.ACTION_UP, keyCode);
        }
    }

    public static final class FocusEventTracker {
        private final List<String> events = new ArrayList<>();
        private final View root;

        FocusEventTracker(View root) {
            this.root = root;
            root.getViewTreeObserver().addOnGlobalFocusChangeListener(
                    (oldFocus, newFocus) -> {
                        events.add("focus_changed: " + viewId(oldFocus) + " -> " + viewId(newFocus));
                    });
        }

        public int getFocusChangeCount() {
            return events.size();
        }

        public List<String> getEvents() {
            return Collections.unmodifiableList(events);
        }

        public String getLastEvent() {
            return events.isEmpty() ? null : events.get(events.size() - 1);
        }

        public boolean hasFocusLostEvent() {
            for (String event : events) {
                if (event.contains(" -> null")) {
                    return true;
                }
            }
            return false;
        }

        public void clear() {
            events.clear();
        }

        private static String viewId(View view) {
            if (view == null) return "null";
            int id = view.getId();
            if (id == View.NO_ID) return view.getClass().getSimpleName();
            return view.getClass().getSimpleName() + "#" + Integer.toHexString(id);
        }
    }

    public static final class LayoutPassCounter {
        private int layoutPassCount;
        private final View root;

        LayoutPassCounter(View root) {
            this.root = root;
            layoutPassCount = 0;
            root.getViewTreeObserver().addOnGlobalLayoutListener(
                    () -> layoutPassCount++);
        }

        public int getLayoutPassCount() {
            return layoutPassCount;
        }

        public void reset() {
            layoutPassCount = 0;
        }
    }

    public static final class ViewFocusSimulator {
        private final View root;
        private final List<View> focusHistory = new ArrayList<>();
        private final List<KeyEvent> keyHistory = new ArrayList<>();

        ViewFocusSimulator(View root) {
            this.root = root;
        }

        public View dispatchDpadDown() {
            return dispatchDpad(KeyEvent.KEYCODE_DPAD_DOWN, View.FOCUS_DOWN);
        }

        public View dispatchDpadUp() {
            return dispatchDpad(KeyEvent.KEYCODE_DPAD_UP, View.FOCUS_UP);
        }

        public View dispatchDpadLeft() {
            return dispatchDpad(KeyEvent.KEYCODE_DPAD_LEFT, View.FOCUS_LEFT);
        }

        public View dispatchDpadRight() {
            return dispatchDpad(KeyEvent.KEYCODE_DPAD_RIGHT, View.FOCUS_RIGHT);
        }

        public View dispatchDpad(int keyCode, int focusDirection) {
            View currentFocus = root.findFocus();
            if (currentFocus == null) {
                currentFocus = root;
            }

            KeyEvent down = new KeyEvent(KeyEvent.ACTION_DOWN, keyCode);
            KeyEvent up = new KeyEvent(KeyEvent.ACTION_UP, keyCode);
            keyHistory.add(down);
            keyHistory.add(up);

            boolean downHandled = currentFocus.dispatchKeyEvent(down);
            boolean upHandled = currentFocus.dispatchKeyEvent(up);

            if (downHandled || upHandled) {
                View newFocus = root.findFocus();
                if (newFocus != null) {
                    focusHistory.add(newFocus);
                }
                return newFocus;
            }

            View nextFocus = currentFocus.focusSearch(focusDirection);
            if (nextFocus != null && nextFocus != currentFocus) {
                nextFocus.requestFocus();
                focusHistory.add(nextFocus);
                return nextFocus;
            }

            return currentFocus;
        }

        public void rapidDpadDown(int times) {
            for (int i = 0; i < times; i++) {
                dispatchDpadDown();
            }
        }

        public void rapidDpadRight(int times) {
            for (int i = 0; i < times; i++) {
                dispatchDpadRight();
            }
        }

        public View getLastFocusedView() {
            return focusHistory.isEmpty() ? null : focusHistory.get(focusHistory.size() - 1);
        }

        public int getKeyEventCount() {
            return keyHistory.size();
        }

        public List<View> getFocusHistory() {
            return Collections.unmodifiableList(focusHistory);
        }

        public void clear() {
            focusHistory.clear();
            keyHistory.clear();
        }
    }
}