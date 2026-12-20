package org.example.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 敏感信息脱敏规则单元测试（M3）。
 *
 * 覆盖两类用例：
 * 1. 五类敏感信息必须被正确掩码，且保留可供核对的部分（尾号/前后几位）；
 * 2. 误伤防护——剂量、金额、年龄这类数字不得被当成敏感号码。
 *
 * 第二类是这套规则最容易回归的地方：改动任一正则都可能让「138元」变成银行卡号，
 * 因此单独固化断言。
 */
class MaskServiceTest {

    private final MaskService maskService = new MaskService();

    @Test
    @DisplayName("手机号保留前3后4")
    void masksPhone() {
        MaskService.MaskResult r = maskService.mask("医生你打我电话13812345678吧");
        assertEquals("医生你打我电话138****5678吧", r.masked());
        assertEquals(1, r.hits());
        assertTrue(r.types().contains("手机号"));
    }

    @Test
    @DisplayName("身份证保留前6后4，且不被银行卡规则先截断")
    void masksIdCard() {
        MaskService.MaskResult r = maskService.mask("我的身份证号是450322199001011234谢谢");
        assertEquals("我的身份证号是450322********1234谢谢", r.masked());
        assertTrue(r.types().contains("身份证号"));
    }

    @Test
    @DisplayName("银行卡仅保留后4位")
    void masksBankCard() {
        MaskService.MaskResult r = maskService.mask("卡号6222021234567890123转过去");
        assertEquals("卡号**** **** **** 0123转过去", r.masked());
        assertTrue(r.types().contains("银行卡号"));
    }

    @Test
    @DisplayName("邮箱用户名只留首字母")
    void masksEmail() {
        MaskService.MaskResult r = maskService.mask("发我邮箱zhangsan@example.com");
        assertEquals("发我邮箱z***@example.com", r.masked());
        assertTrue(r.types().contains("邮箱"));
    }

    @Test
    @DisplayName("门牌号只隐藏房间号，保留楼栋单元")
    void masksAddress() {
        MaskService.MaskResult r = maskService.mask("我住3栋2单元501室");
        assertEquals("我住3栋2单元***室", r.masked());
        assertTrue(r.types().contains("门牌号"));
    }

    @Test
    @DisplayName("误伤防护：剂量、金额、年龄都不应被掩码")
    void keepsDoseAmountAndAge() {
        assertEquals("这个药每次吃0.5g一天两次", maskService.mask("这个药每次吃0.5g一天两次").masked());
        assertEquals("挂号费138元已经交了", maskService.mask("挂号费138元已经交了").masked());
        assertEquals("今年65岁了血压有点高", maskService.mask("今年65岁了血压有点高").masked());
    }

    @Test
    @DisplayName("多类混合可同时掩码")
    void masksMultipleTypes() {
        MaskService.MaskResult r = maskService.mask("我叫李四电话13900001111住5栋301室卡号6222021234567890");
        assertTrue(r.masked().contains("139****1111"));
        assertTrue(r.masked().contains("***室"));
        assertTrue(r.masked().contains("7890"));
        assertTrue(r.hits() >= 3);
    }

    @Test
    @DisplayName("空输入不抛异常")
    void handlesEmpty() {
        assertEquals("", maskService.mask("").masked());
        assertEquals("", maskService.mask(null).masked());
        assertEquals(0, maskService.mask(null).hits());
    }

    @Test
    @DisplayName("日志脱敏与展示脱敏口径一致")
    void logSafeMatchesMask() {
        String text = "电话13812345678";
        assertEquals(maskService.mask(text).masked(), maskService.logSafe(text));
        assertFalse(maskService.logSafe(text).contains("13812345678"));
    }
}
