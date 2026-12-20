package org.example.controller;

import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.entity.User;
import org.example.service.LogService;
import org.example.service.UserService;
import org.json.JSONObject;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 用户账号控制器（阶段六 · 板块一）。
 *
 * 提供注册 / 登录 / 个人信息 / 修改密码 / 退出登录五个接口。
 * 登录态采用 HttpSession：
 *   登录成功写入会话（key=userId），个人信息与改密据此识别当前用户，退出登录销毁会话。
 *   前端依赖同源 Cookie 自动携带会话（开发环境经 vite proxy、生产环境同源部署均为同源）。
 *
 * 统一返回结构沿用项目约定：{ code: 0成功/1失败, msg, data }，
 * 返回类型 ResponseEntity&lt;JSONObject&gt; + produces = APPLICATION_JSON_VALUE，
 * 由 org.example.config.JsonConfig 注册的序列化器负责正确输出。
 */
@Slf4j
@RestController
@RequestMapping("/api/user")
@RequiredArgsConstructor
public class UserController {

    /** 会话中保存当前用户ID的键 */
    private static final String SESSION_USER_ID = "userId";

    private static final int USERNAME_MIN = 2;
    private static final int USERNAME_MAX = 50;
    private static final int PASSWORD_MIN = 6;
    private static final int PASSWORD_MAX = 64;

    /** 用户账号服务 */
    private final UserService userService;

    /** 系统日志服务（板块六：关键动作留痕） */
    private final LogService logService;

    /**
     * 注册：用户名查重 → BCrypt 加密落库。
     *
     * @return 成功 {code:0, data:{userId, username, createdAt}}；失败 {code:1, msg}
     */
    @PostMapping(value = "/register", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> register(@RequestBody Map<String, String> body) {
        JSONObject result = new JSONObject();
        String username = trimToNull(body.get("username"));
        String password = body.get("password");

        String invalid = validateCredentials(username, password);
        if (invalid != null) {
            return fail(result, invalid);
        }
        if (userService.existsByUsername(username)) {
            return fail(result, "用户名已被注册");
        }

        User user = userService.register(username, password);
        logService.record(LogService.ACTOR_USER, user.getId(), user.getUsername(), "REGISTER", "用户注册成功");
        return ok(result, toData(user));
    }

    /**
     * 登录：校验通过则写入会话。
     *
     * @return 成功 {code:0, data:{userId, username, createdAt}}；失败 {code:1, msg:"用户名或密码错误"}
     */
    @PostMapping(value = "/login", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> login(@RequestBody Map<String, String> body, HttpSession session) {
        JSONObject result = new JSONObject();
        String username = trimToNull(body.get("username"));
        String password = body.get("password");

        if (username == null || password == null || password.isEmpty()) {
            return fail(result, "请输入用户名和密码");
        }

        User user = userService.login(username, password);
        if (user == null) {
            logService.record(LogService.ACTOR_USER, null, username, "LOGIN_FAIL", "用户登录失败");
            return fail(result, "用户名或密码错误");
        }
        // 被管理员停用的账号不允许登录
        if (user.getEnabled() != null && user.getEnabled() == 0) {
            logService.record(LogService.ACTOR_USER, user.getId(), user.getUsername(),
                    "LOGIN_DISABLED", "账号已停用，拒绝登录");
            return fail(result, "账号已被停用，请联系管理员");
        }

        session.setAttribute(SESSION_USER_ID, user.getId());
        log.info("用户登录成功, userId={}, username={}", user.getId(), user.getUsername());
        logService.record(LogService.ACTOR_USER, user.getId(), user.getUsername(), "LOGIN", "用户登录成功");
        return ok(result, toData(user));
    }

    /**
     * 个人信息查看：从会话取当前用户。
     *
     * @return 成功 {code:0, data:{userId, username, createdAt}}；未登录 {code:1, msg:"尚未登录"}
     */
    @GetMapping(value = "/profile", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> profile(HttpSession session) {
        JSONObject result = new JSONObject();
        User user = currentUser(session);
        if (user == null) {
            return fail(result, "尚未登录");
        }
        return ok(result, toData(user));
    }

    /**
     * 修改密码：校验旧密码后更新。
     *
     * @return 成功 {code:0, data:null}；失败 {code:1, msg}
     */
    @PostMapping(value = "/change-password", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> changePassword(@RequestBody Map<String, String> body, HttpSession session) {
        JSONObject result = new JSONObject();
        User user = currentUser(session);
        if (user == null) {
            return fail(result, "尚未登录");
        }

        String oldPassword = body.get("oldPassword");
        String newPassword = body.get("newPassword");
        if (oldPassword == null || oldPassword.isEmpty()) {
            return fail(result, "请输入原密码");
        }
        if (newPassword == null || newPassword.length() < PASSWORD_MIN || newPassword.length() > PASSWORD_MAX) {
            return fail(result, "新密码需为 " + PASSWORD_MIN + "-" + PASSWORD_MAX + " 个字符");
        }
        if (!userService.changePassword(user.getId(), oldPassword, newPassword)) {
            return fail(result, "原密码不正确");
        }
        logService.record(LogService.ACTOR_USER, user.getId(), user.getUsername(),
                "CHANGE_PASSWORD", "用户修改密码");
        return ok(result, null);
    }

    /**
     * 退出登录：销毁会话。无会话时同样返回成功（幂等）。
     */
    @PostMapping(value = "/logout", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> logout(HttpSession session) {
        JSONObject result = new JSONObject();
        User user = currentUser(session);
        if (user != null) {
            logService.record(LogService.ACTOR_USER, user.getId(), user.getUsername(), "LOGOUT", "用户退出登录");
        }
        if (session != null) {
            session.invalidate();
        }
        return ok(result, null);
    }

    /** 读取会话中的当前用户；未登录返回 null */
    private User currentUser(HttpSession session) {
        if (session == null) {
            return null;
        }
        Object uid = session.getAttribute(SESSION_USER_ID);
        if (!(uid instanceof Long)) {
            return null;
        }
        User user = userService.getById((Long) uid);
        // 管理员停用账号后，已登录的会话必须立即失效（与 CommunicationController、
        // ExtensionController 的鉴权口径保持一致），否则停用只拦得住下一次登录
        if (user == null || (user.getEnabled() != null && user.getEnabled() == 0)) {
            return null;
        }
        return user;
    }

    /** 组装用户公开信息（不含密码） */
    private JSONObject toData(User user) {
        JSONObject data = new JSONObject();
        data.put("userId", user.getId());
        data.put("username", user.getUsername());
        data.put("createdAt", user.getCreatedAt() == null ? "" : user.getCreatedAt().toString());
        // 初始口令属于公开信息，这类账号登录后必须先改密才能继续使用
        data.put("mustChangePassword", user.getMustChangePassword() != null && user.getMustChangePassword() == 1);
        return data;
    }

    /** 注册参数校验，返回错误提示；合法返回 null */
    private String validateCredentials(String username, String password) {
        if (username == null) {
            return "请输入用户名";
        }
        if (username.length() < USERNAME_MIN || username.length() > USERNAME_MAX) {
            return "用户名需为 " + USERNAME_MIN + "-" + USERNAME_MAX + " 个字符";
        }
        if (password == null || password.isEmpty()) {
            return "请输入密码";
        }
        if (password.length() < PASSWORD_MIN || password.length() > PASSWORD_MAX) {
            return "密码需为 " + PASSWORD_MIN + "-" + PASSWORD_MAX + " 个字符";
        }
        return null;
    }

    /** 去除首尾空白；空白结果统一返回 null */
    private String trimToNull(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    /** 统一成功返回：{code:0, msg:"success", data} */
    private ResponseEntity<JSONObject> ok(JSONObject result, Object data) {
        result.put("code", 0);
        result.put("msg", "success");
        result.put("data", data == null ? JSONObject.NULL : data);
        return ResponseEntity.ok(result);
    }

    /** 统一失败返回：{code:1, msg, data:null} */
    private ResponseEntity<JSONObject> fail(JSONObject result, String msg) {
        result.put("code", 1);
        result.put("msg", msg);
        result.put("data", JSONObject.NULL);
        return ResponseEntity.ok(result);
    }
}