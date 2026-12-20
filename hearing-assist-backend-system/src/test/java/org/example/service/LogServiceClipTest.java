package org.example.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 系统日志详情裁剪的单元测试。
 *
 * 背景：sys_log.detail 是 VARCHAR(500)，超长内容会被数据库静默截断。
 * 静默截断很危险——看到的是一段「看起来完整」的文字，
 * 实际后面还有内容，排查时容易漏掉真正的线索。
 * 所以裁剪后必须留一个显式标记。
 */
class LogServiceClipTest {

    @Test
    @DisplayName("未超长的内容原样保留")
    void shortDetailIsUntouched () {
        String s = "用户登录成功, userId=3";
        assertEquals(s, LogService.clipDetail(s));
    }

    @Test
    @DisplayName("恰好等于上限的内容不裁剪")
    void exactlyMaxLengthIsUntouched () {
        String s = "a".repeat(LogService.DETAIL_MAX_LENGTH);
        assertEquals(s, LogService.clipDetail(s));
    }

    @Test
    @DisplayName("超长内容裁剪后不超过上限，并带截断标记")
    void longDetailIsClippedWithMark () {
        String s = "内容".repeat(500);
        String out = LogService.clipDetail(s);
        assertTrue(out.length() <= LogService.DETAIL_MAX_LENGTH, "裁剪后长度应不超上限");
        assertTrue(out.contains("已截断"), "应带截断标记: " + out.substring(Math.max(0, out.length() - 20)));
        assertTrue(out.startsWith("内容内容"), "应保留开头内容");
    }

    @Test
    @DisplayName("null 原样返回")
    void nullDetailIsNull () {
        assertNull(LogService.clipDetail(null));
    }

    @Test
    @DisplayName("裁剪点不落在代理对中间")
    void clipDoesNotSplitSurrogatePair () {
        // 用一个双字符 emoji 铺满，确保裁剪边界正好落在代理对上
        String s = "🙂".repeat(400);
        String out = LogService.clipDetail(s);
        assertTrue(out.length() <= LogService.DETAIL_MAX_LENGTH);
        // 统计结尾的未配对代理对数量，应为 0
        int high = 0;
        int low = 0;
        for (int i = 0; i < out.length(); i++) {
            char c = out.charAt(i);
            if (Character.isHighSurrogate(c)) high++;
            if (Character.isLowSurrogate(c)) low++;
        }
        assertEquals(high, low, "不应出现落单的代理字符: " + out.substring(out.length() - 30));
    }
}
