package org.example.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.service.LLMService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 启动时的大模型可用性自检。
 *
 * 目的：把"外部依赖是否可用"从运行期的静默降级，提前到启动日志里的显式结论。
 * 答辩或部署时看一眼控制台就知道大模型通不通，不必等到用户反馈"摘要一直是空的"。
 *
 * 探测在独立线程中进行，不阻塞应用启动——探测失败也不影响系统可用，
 * 因为降级链路（规则抽取）本就是设计的一部分。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LLMHealthStartupRunner implements ApplicationRunner {

    private final LLMService llmService;

    @Override
    public void run(ApplicationArguments args) {
        Thread probe = new Thread(() -> {
            LLMService.HealthStatus h = llmService.checkHealth(true);
            if (h.available()) {
                log.info("大模型自检通过：provider={}, model={}", h.provider(), h.model());
            } else {
                log.warn("大模型自检未通过：provider={}, model={}, 原因={}, 错误码={}。"
                                + "系统已自动切换为规则抽取降级，识别、纠错、脱敏、会话、TTS 等核心功能不受影响。",
                        h.provider(), h.model(), h.reason(), h.errorCode());
            }
        }, "llm-health-check");
        probe.setDaemon(true);
        probe.start();
    }
}
