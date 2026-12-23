package com.zhilv.common;

/**
 * 日志字段清洗:把用户输入/模型输出压成单行并限长,避免一条日志刷屏。
 */
public final class LogUtil {

    private LogUtil() {
    }

    public static String abbr(String value, int max) {
        if (value == null) {
            return null;
        }
        String s = value.replaceAll("\\s+", " ").trim();
        return s.length() <= max ? s : s.substring(0, max) + "…(" + s.length() + "字)";
    }
}
