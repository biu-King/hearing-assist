package org.example.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 识别模型选择（语种 × 拾音方式）的单元测试。
 *
 * 背景：账号内 5 个语音模型全部免费可用，但每个模型只擅长特定场景——
 * 1537 是「手机贴嘴边」的近场模型，1536 是「手机放桌上」的远场模型。
 * 选错模型的代价很直接：对方隔着一张桌子说话时，近场模型会明显掉字。
 *
 * 这条规则必须可复现，所以固化成断言：
 * 远场只对普通话生效；其它语种在远场下回落到自己的模型
 * （把粤语当普通话识别，比识别成粤语但远场效果差一点更糟）。
 */
class SpeechModelPickTest {

    @Test
    @DisplayName("默认贴近说话：普通话用近场模型")
    void defaultIsNearField () {
        assertEquals(1537, SpeechService.devPidOf("MANDARIN", SpeechService.PICKUP_NEAR));
        assertEquals(1537, SpeechService.devPidOf("MANDARIN", null));
        assertEquals(1537, SpeechService.devPidOf(null, null));
    }

    @Test
    @DisplayName("手机放桌上：普通话切到远场模型")
    void mandarinFarUsesFarFieldModel () {
        assertEquals(1536, SpeechService.devPidOf("MANDARIN", SpeechService.PICKUP_FAR));
    }

    @Test
    @DisplayName("远场只对普通话生效，其它语种回落自己的模型")
    void otherLanguagesKeepTheirOwnModel () {
        assertEquals(1637, SpeechService.devPidOf("CANTONESE", SpeechService.PICKUP_FAR));
        assertEquals(1837, SpeechService.devPidOf("SICHUAN", SpeechService.PICKUP_FAR));
        assertEquals(1737, SpeechService.devPidOf("ENGLISH", SpeechService.PICKUP_FAR));
    }

    @Test
    @DisplayName("非法语种回落普通话，非法拾音方式回落贴近")
    void illegalValuesFallBack () {
        assertEquals(1537, SpeechService.devPidOf("Klingon", SpeechService.PICKUP_NEAR));
        assertEquals(1537, SpeechService.devPidOf("Klingon", "whatever"));
        // 非法语种 + 远场：先归一成普通话，再走远场模型
        assertEquals(1536, SpeechService.devPidOf("Klingon", SpeechService.PICKUP_FAR));
    }

    @Test
    @DisplayName("语种大小写与空白不敏感")
    void valuesAreCaseInsensitive () {
        assertEquals(1637, SpeechService.devPidOf("cantonese", SpeechService.PICKUP_NEAR));
        assertEquals(1536, SpeechService.devPidOf(" mandarin ", " FAR "));
    }
}
