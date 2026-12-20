# 任务书 TASK-2026-12-20 · 听障辅助沟通工具 V2（部署 + 场景深化）

> 下发：项目总负责师（CEO）　执行：单 AI 实例按 7 角色切换
> 目标：① 公网部署上线　② 场景深化 4 项功能　③ 全链路验收留痕
> 基线：d:\hearing-assist-backend（35 个 Java 文件 / 22 个 Vue 组件 / 4 张表）

---

## 0. 省额度铁则（全员强制）

1. 每个文件只读一次关键段，禁止反复通读；改动前先 Grep 定位。
2. 不做无验收标准的重构；不新增依赖，优先原生 API 与现有工具类。
3. 能在前端算的不走后端；能命中本地词库的不调大模型。
4. 验收截图只拍关键页；汇报只讲「改了哪些文件 / 验证命令 / 预期结果」。
5. 并行任务一次下发，不逐步确认。

---

## 1. 现状基线（本批禁止重写）

已交付能力：账号体系（BCrypt + 强制改密）、录音转写、要点摘要、语音回话（服务端 TTS 优先 + 原生兜底）、历史检索/删除/导出、大屏字幕、管理后台、引导与知情同意、会话聚合与会话级摘要、术语词库两级纠错、敏感信息脱敏与一次性令牌、多语种识别、三层模型候选链、VAD 底噪校准、无障碍令牌体系。

代码落点：

| 层 | 文件 |
|---|---|
| 控制器 | UserController / CommunicationController / AdminController / ExtensionController / TestController |
| 服务 | SpeechService / LLMService / ConversationService / TermCorrectionService / MaskService / TTSService / ConfirmTokenService / UserService / AdminService / LogService |
| 前端组件 | App.vue + 22 个组件（含 ConversationBar / CoachPanel / PlaybookPanel / TermManager / TranscriptTimeline / ConfirmHost / ToastHost） |
| 表 | user / communication_record / admin / sys_log（另有 conversation / user_term 相关表） |

规则：以上模块只允许**增量改造**，禁止推翻重写；新代码必须复用现有统一返回体 `{code,msg,data}`、HttpSession 身份、AsrResult 失败分类、LLM 降级策略。

---

## 2. 需求洞察：听障用户真正卡在哪

| # | 场景 | 现状痛点 | 本批对策 |
|---|---|---|---|
| 1 | 医院问诊 | 医生语速快、术语多；轮到自己说不出完整句子，越急越说不清 | F1 表达预测 + 已有术语词库 |
| 2 | 药店 / 超市 | 药名、剂量、价格记不住；点头摇头对方看不懂 | F2 确认闭环 |
| 3 | 政务窗口 | 材料清单和时限记不住；工作人员没耐心等打字 | F3 紧急沟通卡 |
| 4 | 突发不适 / 走失 | 无法快速说明身份、病史、联系人 | F3 紧急沟通卡 |
| 5 | 与家人复盘 | 过程说不清，家人无法判断是否需要再跑一趟 | F4 沟通结果分享 |
| 6 | 日常短句 | 同一类话反复打字，输入法联想不懂场景 | F1 上下文联想 |

设计判断：听障用户的**第一痛点是「表达」而不是「理解」**。转写解决听懂，但说不出来仍会让沟通失败。因此本批把资源压到 F1。

---

## 3. 本批功能定义（F1–F4）

### F1 表达预测（P0，用户点名）

**定义**：在「我说给对方听」输入框输入 ≥2 字，或停顿 400ms，给出 3–5 条「我接下来可能要说」的候选；点击即填入并朗读。

**三层候选**：

| 层 | 时延 | 实现 | 降级行为 |
|---|---|---|---|
| L1 本地句式 | ≤50ms | 扩展 `src/data/phrases.js` 为「意图标签 → 句式变体」，前缀/关键词命中 | 始终可用 |
| L2 上下文拼接 | ≤200ms | 取当前会话最近 3 条要点 + 场景标签做规则拼接 | 无上下文则跳过 |
| L3 模型生成 | ≤3s | `POST /api/ext/suggest`，复用 LLM 候选链与降级，结果缓存 5 分钟 | 失败静默，不影响输入 |

**交互**：候选条横向滚动，↑↓ 键选择，回车填入；L3 返回后合并排序，不得闪烁或覆盖已输入内容。

**个性化**：选中/忽略都上报 `POST /api/ext/suggest/feedback`，7 天半衰期加权排序。

**验收**：
- 输入「头」→ ≥3 条候选，至少 1 条含「我头晕想挂内科」类完整句
- 点击候选 → 填入输入框 → 可正常朗读
- 断网 → L1 候选仍出，输入不卡
- 首字到候选 ≤300ms（L1）

### F2 一键确认闭环（P1）

要点卡增加「请对方确认」，大屏显示「是 / 否 / 部分」，结果写回记录。
验收：`confirm_result` 落库为 YES/NO/PARTIAL，历史列表可见徽标。

### F3 紧急沟通卡（P1）

可编辑的身份 / 病史 / 过敏 / 用药 / 联系人卡片；一键全屏大字展示 + 朗读；离线可用（localStorage 优先，登录后同步）。
验收：断网可打开；全屏对比度 ≥7:1；任意页面 2 次点击内到达。

### F4 沟通结果分享（P2）

会话结束生成分享卡（要点 + 时间 + 免责声明），前端 canvas 出图，不上传服务器。
验收：生成 ≤1s，图片含会话摘要与免责声明。

---

## 4. 接口契约（新增，统一 `{code,msg,data}`）

| 方法 | 路径 | 入参 | 返回 |
|---|---|---|---|
| POST | `/api/ext/suggest` | `{text, scene, conversationId}` | `{candidates:[{text, source, score}]}` |
| POST | `/api/ext/suggest/feedback` | `{text, action:adopt\|ignore}` | `null` |
| GET | `/api/ext/emergency-card` | – | `{contentJson, updatedAt}` |
| POST | `/api/ext/emergency-card` | `{contentJson}` | `null` |
| POST | `/api/communication/record/{id}/confirm` | `{result:YES\|NO\|PARTIAL}` | `null` |
| GET | `/api/ext/conversation/{id}/share-card` | – | `{text}` |

约束：身份一律取 HttpSession；thinking 与模型调用超时 3s；无 Key 时返回 L1/L2 结果并标 `degraded:true`。

---

## 5. 数据库变更（`db/migration_v2.sql`，幂等）

```sql
ALTER TABLE communication_record
  ADD COLUMN IF NOT EXISTS confirm_result VARCHAR(8) NULL,
  ADD COLUMN IF NOT EXISTS confirmed_at DATETIME NULL;

CREATE TABLE IF NOT EXISTS suggest_log (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  scene VARCHAR(32) NULL,
  input_text VARCHAR(200) NULL,
  candidate VARCHAR(500) NULL,
  action VARCHAR(16) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_suggest_user_created (user_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS emergency_card (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  content_json LONGTEXT NULL,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_emergency_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

回滚语句随脚本注释保留；生产执行前先 `mysqldump`。

---

## 6. 角色任务与交付物

| 角色 | 任务 | 交付物 | 验收点 |
|---|---|---|---|
| PM | 冻结 F1–F4 范围与接口 | 验收清单（上表） | 无范围蔓延 |
| UI | 候选条、紧急卡、确认条样式 | 复用 `global.scss` 令牌的样式片段 | 对比度 ≥7:1、大字模式不溢出 |
| DEV_FRONTEND | 候选条接入 TalkBackPanel；新增 EmergencyCard.vue / ShareCard.vue | 组件 + api 封装 | 输入不卡、断网可用 |
| DEV_BACKEND | ExtensionController 增 4 接口 + SuggestService | Java 代码 | 3s 超时、失败降级 |
| DEV_DB | migration_v2.sql | DDL + 回滚 | 幂等可重跑 |
| QA | 六场景实测 + 断网 + 390×844 | Bug 清单 | console 0 error |
| DEVOPS | Sealos 一体站部署（§7） | 公网 URL | 全链路 HTTPS 可用 |
| KEEPER | 更新记忆与技巧库 | project_memory.md | 含根因与验证步骤 |

改动边界：`App.vue` 增量不超过 30 行；不得修改现有接口返回结构；不得引入新 npm 依赖。

---

## 7. 部署任务（DEVOPS）

**形态决策**：只做 Sealos 单一体站（Spring Boot 托管前端产物），不拆 GitHub Pages。
理由：本系统强依赖同源 Session Cookie，拆域会引入 CORS 与 Cookie SameSite 成本，收益为零。

**目标**：`https://hearing.sealoshzh.site`（以实际 Ingress 为准）

**步骤**：
1. `mvn -o -B package` 重新打包（当前 target 内 jar 为旧版）
2. `docker build -t ghcr.io/biu-king/hearing-assist:latest .`
3. `docker push ghcr.io/biu-king/hearing-assist:latest`（镜像设为 public）
4. `kubectl apply`：Deployment(app, 1 副本, 8080) + Service + Ingress + MySQL(Deployment + PVC) + Secret
5. 初始化：容器启动后执行 `db/schema.sql` 与 `db/migration_v2.sql`

**硬约束**：
- 密钥只走 K8s Secret / 环境变量，镜像内不得含 `application.yml`（`.dockerignore` 已排除）
- 数据库密码不得写进 YAML 明文提交
- 先本地 `java -jar` 跑通，再上云
- 命名空间沿用 `ns-6f79t2ir`，资源前缀 `hearing-`

**验收**：HTTPS 200 → 注册 → 登录 → 上传音频 → 摘要 → TTS → 历史；Pod 重启后数据仍在。

---

## 8. 风险与回滚

| 风险 | 触发条件 | 处置 |
|---|---|---|
| Sealos 授权过期 | kubectl Unauthorized | 重新执行 `sealos-auth.mjs login https://hzh.sealos.run`，用户点击链接 |
| Docker 未运行 | docker API 连不上 | 启动 Docker Desktop 后重试 |
| PVC 不可用 | StorageClass 缺失 | 改 `emptyDir` + 每日 mysqldump 导出，并声明数据不持久 |
| 镜像拉取失败 | GHCR 私有 | 仓库设为 public 或配置 imagePullSecret |
| 公开域名冲突 | Ingress 409 | 换前缀 `hearing2-` 并重试 |
| 模型超时拖慢输入 | 网络抖动 | 前端 3s 超时 + L1/L2 兜底，禁止阻塞 UI |

回滚：`kubectl rollout undo deployment/hearing-assist-app -n ns-6f79t2ir`

---

## 9. 交付节奏

| 批次 | 内容 | 完成标志 |
|---|---|---|
| D1 | 现有版本部署上线 | 公网 URL 可注册登录、上传出摘要 |
| D2 | F1 本地层 + `/api/ext/suggest` | 输入「头」出候选 |
| D3 | F1 模型层 + 反馈排序 | 候选含完整句，选中后排序生效 |
| D4 | F2 确认闭环 + F3 紧急卡 | 确认结果落库；断网可展示紧急卡 |
| D5 | F4 分享卡 + QA 回归 + KEEPER 归档 | 六场景通过，记忆更新 |

每批只报三件事：改了哪些文件、验证命令、预期结果。
