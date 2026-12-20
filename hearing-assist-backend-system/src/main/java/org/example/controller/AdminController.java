package org.example.controller;

import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.entity.Admin;
import org.example.entity.CommunicationRecord;
import org.example.entity.SysLog;
import org.example.entity.User;
import org.example.service.AdminService;
import org.example.service.LogService;
import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 管理员后台控制器（板块六）。
 *
 * 功能：管理员登录 / 退出 / 个人信息、用户管理（列表 + 启用停用）、
 * 记录管理（查看全部 + 删除）、数据统计、系统日志。
 *
 * 登录态同样采用 HttpSession，但使用独立键 adminId，与普通用户 userId 完全隔离；
 * 仅本控制器内的接口会校验该会话，绝不与用户侧接口串联。
 *
 * 统一返回结构沿用项目约定：{ code: 0成功/1失败, msg, data }。
 */
@Slf4j
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    /** 会话中保存当前管理员ID的键（与用户侧 userId 隔离） */
    private static final String SESSION_ADMIN_ID = "adminId";

    /** 列表类接口默认返回条数上限 */
    private static final int DEFAULT_LIMIT = 200;

    /** 密码长度下限 */
    private static final int PASSWORD_MIN = 6;

    /** 密码长度上限 */
    private static final int PASSWORD_MAX = 64;

    private final AdminService adminService;
    private final LogService logService;

    /**
     * 管理员登录。
     *
     * @return 成功 {code:0, data:{adminId, username, createdAt}}；失败 {code:1, msg}
     */
    @PostMapping(value = "/login", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> login(@RequestBody Map<String, String> body, HttpSession session) {
        JSONObject result = new JSONObject();
        String username = trimToNull(body.get("username"));
        String password = body.get("password");
        if (username == null || password == null || password.isEmpty()) {
            return fail(result, "请输入管理员账号和密码");
        }

        Admin admin = adminService.login(username, password);
        if (admin == null) {
            logService.record(LogService.ACTOR_ADMIN, null, username, "ADMIN_LOGIN_FAIL", "管理员登录失败");
            return fail(result, "管理员账号或密码错误");
        }

        session.setAttribute(SESSION_ADMIN_ID, admin.getId());
        logService.record(LogService.ACTOR_ADMIN, admin.getId(), admin.getUsername(),
                "ADMIN_LOGIN", "管理员登录成功");
        return ok(result, toAdminData(admin));
    }

    /**
     * 管理员退出登录：销毁会话（幂等）。
     */
    @PostMapping(value = "/logout", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> logout(HttpSession session) {
        JSONObject result = new JSONObject();
        Admin admin = currentAdmin(session);
        if (admin != null) {
            logService.record(LogService.ACTOR_ADMIN, admin.getId(), admin.getUsername(),
                    "ADMIN_LOGOUT", "管理员退出登录");
        }
        if (session != null) {
            session.invalidate();
        }
        return ok(result, null);
    }

    /**
     * 管理员修改密码。
     *
     * 补上这条接口的原因：管理端此前没有改密入口，
     * 初始口令 admin123 一旦启用就没有办法在系统内更换。
     *
     * @return 成功 {code:0}；失败 {code:1, msg}
     */
    @PostMapping(value = "/change-password", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> changePassword(@RequestBody Map<String, String> body, HttpSession session) {
        JSONObject result = new JSONObject();
        Admin admin = currentAdmin(session);
        if (admin == null) {
            return fail(result, "管理员尚未登录");
        }
        String oldPassword = body.get("oldPassword");
        String newPassword = body.get("newPassword");
        if (oldPassword == null || oldPassword.isEmpty()) {
            return fail(result, "请输入原密码");
        }
        if (newPassword == null || newPassword.length() < PASSWORD_MIN || newPassword.length() > PASSWORD_MAX) {
            return fail(result, "新密码需为 " + PASSWORD_MIN + "-" + PASSWORD_MAX + " 个字符");
        }
        if (!adminService.changePassword(admin.getId(), oldPassword, newPassword)) {
            return fail(result, "原密码不正确");
        }
        logService.record(LogService.ACTOR_ADMIN, admin.getId(), admin.getUsername(),
                "ADMIN_CHANGE_PASSWORD", "管理员修改密码");
        return ok(result, null);
    }

    /**
     * 当前管理员信息（用于前端刷新时校验会话是否仍有效）。
     */
    @GetMapping(value = "/profile", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> profile(HttpSession session) {
        JSONObject result = new JSONObject();
        Admin admin = currentAdmin(session);
        if (admin == null) {
            return fail(result, "管理员尚未登录");
        }
        return ok(result, toAdminData(admin));
    }

    /**
     * 用户列表（可按用户名模糊筛选）。
     *
     * @return {code:0, data:[{userId, username, createdAt, enabled}]}
     */
    @GetMapping(value = "/users", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> users(@RequestParam(value = "keyword", required = false) String keyword,
                                            HttpSession session) {
        JSONObject result = new JSONObject();
        if (currentAdmin(session) == null) {
            return fail(result, "管理员尚未登录");
        }

        List<User> list = adminService.listUsers(keyword);
        JSONArray arr = new JSONArray();
        for (User u : list) {
            JSONObject o = new JSONObject();
            o.put("userId", u.getId());
            o.put("username", u.getUsername());
            o.put("createdAt", u.getCreatedAt() == null ? "" : u.getCreatedAt().toString());
            o.put("enabled", u.getEnabled() == null ? 1 : u.getEnabled());
            arr.put(o);
        }
        return ok(result, arr);
    }

    /**
     * 启用 / 停用用户账号。
     *
     * @param enabled 请求体 {enabled: 1或0}
     */
    @PostMapping(value = "/users/{id}/status", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> setUserStatus(@PathVariable("id") Long id,
                                                    @RequestBody Map<String, Object> body,
                                                    HttpSession session) {
        JSONObject result = new JSONObject();
        Admin admin = currentAdmin(session);
        if (admin == null) {
            return fail(result, "管理员尚未登录");
        }

        Object raw = body.get("enabled");
        boolean enabled = raw != null && ("1".equals(String.valueOf(raw)) || "true".equalsIgnoreCase(String.valueOf(raw)));
        if (!adminService.setUserEnabled(id, enabled)) {
            return fail(result, "用户不存在");
        }
        logService.record(LogService.ACTOR_ADMIN, admin.getId(), admin.getUsername(),
                enabled ? "ENABLE_USER" : "DISABLE_USER", "操作用户 userId=" + id);
        return ok(result, null);
    }

    /**
     * 全部沟通记录（可按关键词筛选，附带用户名）。
     */
    @GetMapping(value = "/records", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> records(@RequestParam(value = "keyword", required = false) String keyword,
                                              @RequestParam(value = "limit", required = false, defaultValue = "200") int limit,
                                              HttpSession session) {
        JSONObject result = new JSONObject();
        if (currentAdmin(session) == null) {
            return fail(result, "管理员尚未登录");
        }

        Map<Long, String> names = adminService.usernameMap();
        List<CommunicationRecord> list = adminService.listRecords(keyword, limit);
        JSONArray arr = new JSONArray();
        for (CommunicationRecord r : list) {
            JSONObject o = new JSONObject();
            o.put("id", r.getId());
            o.put("userId", r.getUserId());
            o.put("username", names.getOrDefault(r.getUserId(), "（已删除用户）"));
            o.put("transcript", r.getTranscript());
            o.put("summaryJson", r.getSummaryJson());
            o.put("createdAt", r.getCreatedAt() == null ? "" : r.getCreatedAt().toString());
            arr.put(o);
        }
        return ok(result, arr);
    }

    /**
     * 删除一条沟通记录（管理违规内容）。
     */
    @DeleteMapping(value = "/records/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> deleteRecord(@PathVariable("id") Long id, HttpSession session) {
        JSONObject result = new JSONObject();
        Admin admin = currentAdmin(session);
        if (admin == null) {
            return fail(result, "管理员尚未登录");
        }
        if (!adminService.deleteRecord(id)) {
            return fail(result, "记录不存在");
        }
        logService.record(LogService.ACTOR_ADMIN, admin.getId(), admin.getUsername(),
                "DELETE_RECORD", "删除记录 recordId=" + id);
        return ok(result, null);
    }

    /**
     * 数据统计：总用户数、总沟通次数等。
     */
    @GetMapping(value = "/stats", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> stats(HttpSession session) {
        JSONObject result = new JSONObject();
        if (currentAdmin(session) == null) {
            return fail(result, "管理员尚未登录");
        }
        JSONObject data = new JSONObject(adminService.stats());
        return ok(result, data);
    }

    /**
     * 系统日志（最近若干条，倒序）。
     */
    @GetMapping(value = "/logs", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JSONObject> logs(@RequestParam(value = "limit", required = false, defaultValue = "200") int limit,
                                           HttpSession session) {
        JSONObject result = new JSONObject();
        if (currentAdmin(session) == null) {
            return fail(result, "管理员尚未登录");
        }

        List<SysLog> list = adminService.listLogs(limit);
        JSONArray arr = new JSONArray();
        for (SysLog s : list) {
            JSONObject o = new JSONObject();
            o.put("id", s.getId());
            o.put("actorType", s.getActorType());
            o.put("actorId", s.getActorId());
            o.put("actorName", s.getActorName());
            o.put("action", s.getAction());
            o.put("detail", s.getDetail());
            o.put("createdAt", s.getCreatedAt() == null ? "" : s.getCreatedAt().toString());
            arr.put(o);
        }
        return ok(result, arr);
    }

    /** 读取会话中的当前管理员；未登录返回 null */
    private Admin currentAdmin(HttpSession session) {
        if (session == null) {
            return null;
        }
        Object id = session.getAttribute(SESSION_ADMIN_ID);
        if (!(id instanceof Long)) {
            return null;
        }
        return adminService.getById((Long) id);
    }

    /** 组装管理员公开信息（不含密码） */
    private JSONObject toAdminData(Admin admin) {
        JSONObject data = new JSONObject();
        data.put("adminId", admin.getId());
        data.put("username", admin.getUsername());
        data.put("createdAt", admin.getCreatedAt() == null ? "" : admin.getCreatedAt().toString());
        // 初始口令属于公开信息，这类账号登录后必须先改密才能继续使用
        data.put("mustChangePassword", admin.getMustChangePassword() != null && admin.getMustChangePassword() == 1);
        return data;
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