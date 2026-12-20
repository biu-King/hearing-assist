package org.example.config;

import lombok.extern.slf4j.Slf4j;
import org.json.JSONObject;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 全局异常兜底。
 *
 * 存在的理由：此前上传超限返回空的 413 响应体、未知路径与未捕获异常返回
 * Spring 默认错误页（带 timestamp/path 等内部信息），与项目统一的
 * {code,msg,data} 契约不一致，前端只能显示一句「请求失败」。
 * 这里把三类边界异常收敛成统一结构，既避免泄露内部信息，也让前端能拿到中文提示。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * 上传文件超过 10MB 限制（Tomcat 在进入 Controller 前抛出）。
     *
     * @param e 超限异常
     * @return 统一结构的 413 响应
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<JSONObject> handleTooLarge(MaxUploadSizeExceededException e) {
        log.warn("上传文件超过大小限制: {}", e.getMessage());
        return body("音频文件过大，请控制在 10MB 以内（约 5 分钟录音）", 413);
    }

    /**
     * 访问不存在的接口/静态资源。
     *
     * @param e 资源未找到异常
     * @return 统一结构的 404 响应
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<JSONObject> handleNotFound(NoResourceFoundException e) {
        return body("请求的接口不存在", 404);
    }

    /**
     * 兜底：任何未被 Controller 内部捕获的异常。
     *
     * @param e 异常
     * @return 统一结构的 500 响应，堆栈只进日志不出接口
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<JSONObject> handleAny(Exception e) {
        log.error("未处理异常", e);
        return body("服务异常，请稍后重试", 500);
    }

    /**
     * 构造统一响应体。
     *
     * @param msg    中文提示
     * @param status HTTP 状态码
     * @return 响应实体
     */
    private ResponseEntity<JSONObject> body(String msg, int status) {
        JSONObject o = new JSONObject();
        o.put("code", 1);
        o.put("msg", msg);
        o.put("data", JSONObject.NULL);
        return ResponseEntity.status(status).body(o);
    }
}
