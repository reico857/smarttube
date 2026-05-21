package com.liskovsoft.smartyoutubetv2.tv.focus;

import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowView;

/**
 * FakeFocusEvent - 用于模拟焦点事件的工具类
 * 避免依赖真实遥控器输入，方便测试
 */
public class FakeFocusEvent {

    public static final int DIRECTION_UP = View.FOCUS_UP;
    public static final int DIRECTION_DOWN = View.FOCUS_DOWN;
    public static final int DIRECTION_LEFT = View.FOCUS_LEFT;
    public static final int DIRECTION_RIGHT = View.FOCUS_RIGHT;

    private FakeFocusEvent() {}

    /**
     * 模拟向上导航
     */
    public static boolean navigateUp(View currentFocus) {
        return navigate(currentFocus, DIRECTION_UP);
    }

    /**
     * 模拟向下导航
     */
    public static boolean navigateDown(View currentFocus) {
        return navigate(currentFocus, DIRECTION_DOWN);
    }

    /**
     * 模拟向左导航
     */
    public static boolean navigateLeft(View currentFocus) {
        return navigate(currentFocus, DIRECTION_LEFT);
    }

    /**
     * 模拟向右导航
     */
    public static boolean navigateRight(View currentFocus) {
        return navigate(currentFocus, DIRECTION_RIGHT);
    }

    /**
     * 通用导航方法
     */
    public static boolean navigate(View currentFocus, int direction) {
        if (currentFocus == null) {
            return false;
        }

        View nextFocus = currentFocus.focusSearch(direction);
        if (nextFocus != null && nextFocus != currentFocus) {
            setFocus(nextFocus);
            return true;
        }
        return false;
    }

    /**
     * 设置焦点到指定视图
     */
    public static boolean setFocus(View view) {
        if (view == null || !view.isFocusable()) {
            return false;
        }
        
        ShadowView shadowView = Shadows.shadowOf(view);
        boolean hadFocus = view.hasFocus();
        
        // 先清除其他视图的焦点
        clearFocusFromAncestors(view);
        
        // 设置当前视图焦点
        view.requestFocus();
        shadowView.setHasFocus(true);
        
        if (!hadFocus) {
            dispatchFocusChange(view, true);
        }
        
        return view.hasFocus();
    }

    /**
     * 清除视图及其子视图的焦点
     */
    public static void clearFocus(View view) {
        if (view == null) {
            return;
        }
        
        ShadowView shadowView = Shadows.shadowOf(view);
        boolean hadFocus = view.hasFocus();
        
        view.clearFocus();
        shadowView.setHasFocus(false);
        
        if (hadFocus) {
            dispatchFocusChange(view, false);
        }
        
        if (view instanceof ViewGroup) {
            ViewGroup viewGroup = (ViewGroup) view;
            for (int i = 0; i < viewGroup.getChildCount(); i++) {
                clearFocus(viewGroup.getChildAt(i));
            }
        }
    }

    private static void clearFocusFromAncestors(View view) {
        View parent = (View) view.getParent();
        while (parent != null) {
            clearFocus(parent);
            parent = (View) parent.getParent();
        }
    }

    private static void dispatchFocusChange(View view, boolean hasFocus) {
        if (view.getOnFocusChangeListener() != null) {
            view.getOnFocusChangeListener().onFocusChange(view, hasFocus);
        }
    }

    /**
     * 模拟多次快速导航按键
     */
    public static int rapidNavigation(View startingView, int direction, int times, long delayMs) {
        int successfulNavigations = 0;
        View currentFocus = startingView;
        
        for (int i = 0; i < times; i++) {
            if (navigate(currentFocus, direction)) {
                successfulNavigations++;
                // 更新当前焦点
                if (currentFocus != null) {
                    currentFocus = currentFocus.focusSearch(direction);
                }
            }
            
            if (delayMs > 0) {
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        
        return successfulNavigations;
    }

    /**
     * 模拟按键事件
     */
    public static boolean dispatchKeyEvent(View view, int keyCode) {
        if (view == null) {
            return false;
        }
        
        KeyEvent downEvent = new KeyEvent(KeyEvent.ACTION_DOWN, keyCode);
        KeyEvent upEvent = new KeyEvent(KeyEvent.ACTION_UP, keyCode);
        
        boolean handled = view.dispatchKeyEvent(downEvent);
        handled |= view.dispatchKeyEvent(upEvent);
        
        return handled;
    }
}
