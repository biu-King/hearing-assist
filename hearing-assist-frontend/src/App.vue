<template>
  <div ref="appEl" class="app" :class="{ 'app--focus': focusMode }">
    <!-- 管理员后台：独立入口，与用户端界面互斥 -->
    <AdminDashboard v-if="adminMode" @exit="adminMode = false" />

    <template v-else>
      <!-- 会话校验中（首屏加载态） -->
      <p v-if="authChecking" class="app-loading" role="status">
        <SoundWave :bars-count="5" size="md" />
        正在加载…
      </p>

      <!-- 未登录：先登录 / 注册 -->
      <AuthPanel v-else-if="!auth" @authenticated="onAuthenticated" @admin="adminMode = true" />

      <!-- 已登录：无障碍沟通界面 -->
      <template v-else>
        <!-- 已登录：三栏工作台头部 -->
        <header class="app-header">
            <BrandMark :kicker="BRAND.kicker" :subtitle="BRAND.tagline" tone="light" size="lg" />

            <!-- 次级功能入口。
                 改版前「我的词库」只是个侧栏里的加号、「历史记录」藏在
                 右下角悬浮按钮里，用户几乎发现不了。现在提到顶栏，
                 与现实网站的导航位一致：看得见，才用得上。 -->
            <nav class="app-nav" aria-label="工具导航">
              <button class="app-nav__item" type="button" aria-flowto="drawer-panel" @click="openDrawer('playbook', $event)">
                场景剧本
              </button>
              <button class="app-nav__item" type="button" aria-flowto="drawer-panel" @click="openDrawer('terms', $event)">
                我的词库
              </button>
              <button class="app-nav__item app-nav__item--history" type="button" aria-flowto="drawer-panel" @click="openDrawer('history', $event)">
                历史记录
                <span v-if="historyItems.length" class="app-nav__badge">{{ historyItems.length }}</span>
              </button>
              <!-- 求助短语：突发或说不清时，1 次点击打开大字+朗读的求助短句 -->
              <button class="app-nav__item" type="button" @click="quickHelpOpen = true">
                求助短语
              </button>
              <!-- 紧急卡放在导航最后但常驻可见：突发情况下用户只有一两秒的耐心，
                   从任何页面点一次就能全屏展示 -->
              <button class="app-nav__item app-nav__item--sos" type="button" @click="emergencyOpen = true" aria-label="紧急沟通卡">
                紧急卡
              </button>
            </nav>

            <div class="app-header__actions">
              <!-- 录音快捷入口：实测录音面板在 1440px 下位于 Y=972、
                   手机端 Y=1300，首屏不可达。录音是最高频操作，
                   这里给一个首屏可见的入口，点击后滚到面板并聚焦按钮。 -->
              <button
                ref="quickRecordBtn"
                class="quick-record"
                :class="{ 'quick-record--live': recState === 'recording', 'quick-record--busy': recState === 'processing' }"
                type="button"
                :aria-label="recordTitle"
                :disabled="consent !== 'agreed' || mustChangePassword || recState === 'processing'"
                :title="recordTitle"
                @click="jumpToRecord"
              >
                <!-- 录音中：麦克风换成与品牌标同一条波形。
                     用户在页面上滚到哪儿，抬眼就能看到它正在动，
                     不用去确认「到底录上了没有」。 -->
                <SoundWave v-if="recState === 'recording'" :bars-count="5" size="xs" />
                <svg v-else viewBox="0 0 24 24" aria-hidden="true">
                  <rect x="9" y="3" width="6" height="11" rx="3" />
                  <path d="M5.5 11a6.5 6.5 0 0 0 13 0M12 17.5V21" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
                </svg>
                <span>{{ recState === 'recording' ? '录音中' : recState === 'processing' ? '识别中' : '录音' }}</span>
              </button>

              <!-- 大字模式：在诊室、柜台这类嘈杂环境里，
                   一键只留下「对方正在说的那一句话」，字号放到最大。
                   同一颗按钮承担进入与退出：激活后变为实心「返回标准版」，
                   配退出全屏图标，Esc 也可退出，手机端同样留在操作区可见。 -->
              <button
                class="app-nav__item app-nav__item--focus"
                :class="{ 'app-nav__item--focus-on': focusMode }"
                type="button"
                :aria-pressed="focusMode"
                :aria-label="focusMode ? '退出大字模式，返回标准版' : '进入大字模式'"
                :title="focusMode ? '返回标准版（也可按 Esc 退出）' : '大字模式：只看当前原话'"
                @click="toggleFocusMode"
              >
                <svg v-if="focusMode" class="app-nav__focus-icon" viewBox="0 0 24 24" aria-hidden="true">
                  <path d="M9 4v5H4" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" />
                  <path d="M15 4v5h5" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" />
                  <path d="M9 20v-5H4" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" />
                  <path d="M15 20v-5h5" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" />
                </svg>
                <svg v-else class="app-nav__focus-icon" viewBox="0 0 24 24" aria-hidden="true">
                  <path d="M4 9V4h5" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" />
                  <path d="M20 9V4h-5" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" />
                  <path d="M4 15v5h5" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" />
                  <path d="M20 15v5h-5" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" />
                </svg>
                <span>{{ focusMode ? '返回标准版' : '大字模式' }}</span>
              </button>

              <AccountBar
                :user="auth"
                :record-count="totalRecords"
                :last-used-at="lastUsedAt"
                :force-change="mustChangePassword"
                @logout="onLogout"
                @guide="showGuide = true"
                @consent="showConsent = true"
                @changed="onPasswordChanged"
              />
            </div>
        </header>

        <!-- 拒绝隐私说明后，停用录音功能，并保留重新同意的入口 -->
        <p v-if="consent === 'declined'" class="consent-banner" role="status">
          <span>您尚未同意隐私说明，录音功能已停用。</span>
          <button class="btn btn--small" @click="showConsent = true">重新查看并同意</button>
        </p>

        <!-- 初始密码属于公开信息，登录后必须先换成自己的口令 -->
        <p v-if="mustChangePassword" class="consent-banner" role="status">
          <span>当前使用的是初始密码，请先修改为自己的密码；修改后即可开始录音。</span>
        </p>

        <p v-if="globalError" class="global-error" role="alert">
          {{ globalError }}
          <button class="global-error__close" aria-label="关闭提示" @click="globalError = ''">
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <path d="M6 6l12 12M18 6L6 18" />
            </svg>
          </button>
        </p>

        <!-- V4.4 一体化上下文条：会话状态 + 场景/语种收进同一块表面，减少孤立卡片 -->
        <div class="context-strip">
          <!-- 本次沟通会话条（M1）：轮次、结束、会话级摘要 -->
          <ConversationBar
            :conv="conversation"
            :busy="closingConv"
            @close="onCloseConversation"
            @new="onNewConversation"
          />

          <!-- 场景与语种（M1/M4）。服务与技术细节不在主界面呈现，统一收敛到使用声明。 -->
          <ContextBar
            v-model="context"
            @update:modelValue="onContextChange"
          />
        </div>

        <!-- V4.4 一级任务切换：听 / 说 / 学 三个专注工作区。
             桌面端默认保留左听右说双栏，右侧「专注当前栏」可收敛为单栏；
             手机/平板由 taskMode 互斥显示对应栏，底部五槽任务栏是同一状态的镜像入口。 -->
        <div ref="taskBarEl" class="task-bar">
          <div class="task-switch" role="tablist" aria-label="选择要使用的功能">
            <button
              type="button"
              role="tab"
              class="task-switch__btn"
              :class="{ 'is-active': taskMode === 'listen' }"
              :aria-selected="taskMode === 'listen' ? 'true' : 'false'"
              data-task="listen"
              @click="switchTask('listen')"
            >
              <svg class="task-switch__icon" viewBox="0 0 24 24" aria-hidden="true">
                <path d="M4 13.5a8 8 0 0 1 16 0" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
                <rect x="3" y="13" width="4" height="6.5" rx="2" fill="none" stroke="currentColor" stroke-width="1.8" />
                <rect x="17" y="13" width="4" height="6.5" rx="2" fill="none" stroke="currentColor" stroke-width="1.8" />
              </svg>
              <span class="task-switch__label task-switch__label--full">听对方说</span>
              <span class="task-switch__label task-switch__label--short">听</span>
            </button>
            <button
              type="button"
              role="tab"
              class="task-switch__btn"
              :class="{ 'is-active': taskMode === 'speak' }"
              :aria-selected="taskMode === 'speak' ? 'true' : 'false'"
              data-task="speak"
              @click="switchTask('speak')"
            >
              <svg class="task-switch__icon" viewBox="0 0 24 24" aria-hidden="true">
                <path d="M4 6.5h16v9.2H9.2L5 19v-3.3H4z" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" />
                <path d="M8 10h8M8 12.6h5" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" />
              </svg>
              <span class="task-switch__label task-switch__label--full">我说给对方听</span>
              <span class="task-switch__label task-switch__label--short">说</span>
            </button>
            <!-- 保留 out__tab--study 钩子类：V4.3 学习护航回归据此定位并读取 aria-selected -->
            <button
              type="button"
              role="tab"
              class="task-switch__btn task-switch__btn--study out__tab out__tab--study"
              :class="{ 'is-active': taskMode === 'study' }"
              :aria-selected="taskMode === 'study' ? 'true' : 'false'"
              data-task="study"
              @click="switchTask('study')"
            >
              <svg class="task-switch__icon" viewBox="0 0 24 24" aria-hidden="true">
                <path d="M3 5.5 12 3l9 2.5-9 2.5z" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" />
                <path d="M7 7.2V12c0 1.4 2.2 2.6 5 2.6s5-1.2 5-2.6V7.2" fill="none" stroke="currentColor" stroke-width="1.8" />
                <path d="M21 5.6v5" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
              </svg>
              <span class="task-switch__label task-switch__label--full">学习护航</span>
              <span class="task-switch__label task-switch__label--short">学</span>
            </button>
          </div>
          <!-- 桌面专属：把当前任务栏放大为单栏专注视图；窄屏任务本身已互斥，不需要此开关 -->
          <button
            type="button"
            class="lane-focus-toggle"
            :aria-pressed="laneFocus ? 'true' : 'false'"
            @click="laneFocus = !laneFocus"
          >
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <path d="M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
            <span>{{ laneFocus ? '退出专注' : '专注当前栏' }}</span>
          </button>
        </div>

        <!-- 主工作台：读与写分区。
             左栏是「对方说的话」（读），右栏是「我要说的话与沟通产物」（写），
             与现实中的沟通场景一致：一边听，一边准备回应。
             V4.4：work--task-* 驱动窄屏任务互斥；work--focus 驱动桌面单栏专注；
             work--recording 驱动录音中无关栏弱化。 -->
        <main
          class="work"
          :class="[
            `work--task-${taskMode}`,
            { 'work--focus': laneFocus, 'work--recording': recState === 'recording' }
          ]"
        >
          <!-- 核心对话区：桌面端主区（60%） -->
          <div class="work__core">
            <div ref="summaryEl" v-reveal class="panel panel--say zone zone--say">
              <SummaryCards
                :transcript="transcript"
                :summary="summary"
                :scene="context.scene"
                :record-id="activeId"
                :confirm-result="confirmResult"
                @adopt="onAdoptReply"
                @confirm="onConfirmRecord"
              />
              <CorrectionNote
                :corrections-json="correctionsJson"
                :masked-types="maskedTypes"
                :record-id="activeId"
                :has-raw="resultHasRaw"
              />
            </div>

            <!-- 录音提到回放之前：这是最高频、最紧急的操作。
                 实测放在回放之后时，录音按钮在 1440px 下位于 Y=1978px，
                 首屏完全看不到——用户要滚过两屏才能开始录音。 -->
            <div ref="recordPanelEl" v-reveal="{ delay: 70 }" class="panel panel--record zone zone--say zone--record">
              <RecorderPanel
                :disabled="consent !== 'agreed' || mustChangePassword"
                :language="context.language"
                :pickup="context.pickup || 'near'"
                :scene="context.scene"
                v-model:vad-enabled="vadEnabled"
                v-model:vad-sensitivity="vadSensitivity"
                @update:vadEnabled="onVadChange"
                @update:vadSensitivity="onVadChange"
                @success="onSuccess"
                @state="recState = $event"
              />
            </div>

            <!-- 沟通回放：本次会话每一轮的原话都留档。
                 改版前「对方说」只显示最新一轮，用户想回看上一句只能去翻历史记录，
                 而历史记录是按会话存的、看不到本次会话内的完整脉络。 -->
            <div v-reveal class="panel panel--replay zone zone--say zone--replay">
              <h2 class="panel-title panel-title--replay">
                <span class="step step--replay" aria-hidden="true">
                  <svg viewBox="0 0 24 24">
                    <circle cx="12" cy="12" r="8" />
                    <path d="M12 7.5V12l3 1.8" />
                  </svg>
                </span> 沟通回放
                <span v-if="sessionRecords.length" class="panel-title__meta">{{ sessionRecords.length }} 轮</span>
                <!-- 会话选择器：沟通结束后回看那次会话的完整脉络。
                     此前只能看到当前会话的记录，历史会话点开只有单条，
                     看不到那一次沟通的全貌。 -->
                <label class="replay-pick">
                  <span class="visually-hidden">选择要回看的会话</span>
                  <select
                    v-model="viewConvId"
                    class="replay-pick__select"
                    @change="onViewConvChange"
                  >
                    <option :value="null">本次沟通</option>
                    <option v-for="c in convList" :key="c.id" :value="c.id">
                      {{ convOptionLabel(c) }}
                    </option>
                  </select>
                </label>
              </h2>
              <TranscriptTimeline :records="sessionRecords" :active-id="activeId" />
              <!-- 学习护航二期：把本次沟通/课堂的整段转写一键送入右栏「学习护航」整理成笔记 -->
              <button
                type="button"
                class="replay-study-btn"
                :disabled="!canSendToStudy"
                @click="sendSessionToStudy"
              >
                <span aria-hidden="true">📚</span>
                把{{ sessionRecords.length ? `本次 ${sessionRecords.length} 轮转写` : '当前转写' }}整理成学习笔记
              </button>
            </div>
          </div>

          <!-- 侧轨：我方输出与沟通产物（桌面端 40%） -->
          <div class="work__side" :class="{ 'work__side--sticky': sideSticky }">
            <div ref="talkPanelEl" v-reveal="{ delay: 60 }" class="panel panel--talk zone zone--talk">
              <TalkBackPanel
                ref="talkPanel"
                v-model:draft="talkDraft"
                :scene="context.scene"
                :recent-points="talkRecentPoints"
                :conversation-id="conversation.id"
              />
            </div>

            <!-- 会话产物：教练建议与核对清单同属「这次沟通之后要做什么」，
                 放在一个标签页里，避免侧轨被切成三个互不相干的方块。 -->
            <div v-reveal="{ delay: 110 }" class="panel panel--output zone zone--output">
              <div class="out__tabs" role="tablist" aria-label="会话产物">
                <button
                  class="out__tab"
                  role="tab"
                  type="button"
                  :aria-selected="outputTab === 'coach'"
                  @click="outputTab = 'coach'"
                >
                  沟通教练
                </button>
                <button
                  class="out__tab"
                  role="tab"
                  type="button"
                  :aria-selected="outputTab === 'checklist'"
                  @click="outputTab = 'checklist'"
                >
                  核对清单
                </button>
                <button
                  class="out__tab"
                  role="tab"
                  type="button"
                  :aria-selected="outputTab === 'share'"
                  @click="outputTab = 'share'"
                >
                  分享卡
                </button>
                <!-- 循证创新 P0-2：电话沟通护航（拨打前预演→通话中协助→挂机后整理） -->
                <button
                  class="out__tab out__tab--escort"
                  role="tab"
                  type="button"
                  :aria-selected="outputTab === 'escort'"
                  @click="outputTab = 'escort'"
                >
                  电话护航
                </button>
                <!-- V4.4：「学习护航」已升级为一级任务，按钮移至顶部 .task-switch
                     （保留 out__tab--study 类与 aria-selected 钩子）。 -->
              </div>

              <div v-show="outputTab === 'coach'" role="tabpanel" aria-label="沟通教练">
                <CoachPanel
                  :conversation-id="conversation.id"
                  :scene="context.scene"
                  :turn-count="conversation.turnCount"
                  @adopt="onAdoptReply"
                  @missed="onCoachMissed"
                  @result="onCoachResult"
                />
              </div>

              <div v-show="outputTab === 'checklist'" role="tabpanel" aria-label="核对清单">
                <ChecklistPanel :scene="context.scene" :summary="summary" :missed="coachMissed" :history-text="sceneHistoryText" />
              </div>

              <!-- F4 分享卡：会话要点 + 时间 + 免责声明，一键出图发家人 -->
              <div v-show="outputTab === 'share'" role="tabpanel" aria-label="分享卡">
                <ShareCard :conversation-id="conversation.id || null" />
              </div>

              <!-- 循证创新：电话沟通护航，独立于面对面会话，无需 conversationId -->
              <div v-show="outputTab === 'escort'" role="tabpanel" aria-label="电话沟通护航">
                <CallEscortPanel />
              </div>

            </div>
          </div>
        </main>

        <!-- V4.4 学习护航独立工作区：从「会话产物」页签升级为一级任务。
             用 v-show 而非 v-if 切换，保留笔记生成结果与组件内状态；
             顶部任务切换按钮保留 out__tab--study 钩子类供回归脚本定位。 -->
        <section
          v-show="taskMode === 'study'"
          class="study-workspace"
          aria-label="课堂学习护航"
        >
          <StudyPanel />
        </section>

        <footer class="app-footer">
          <span>本工具仅用于辅助沟通，识别结果可能存在误差，请以对方原话为准。</span>
        </footer>

        <!-- 手机端底部五槽任务栏（V4.4）：听 / 说 / 中央录音 / 学 / 工具。
             与顶部 .task-switch 共享 taskMode；中央录音键先切到「听」再直达录音面板。
             桌面端不显示；抽屉打开时隐藏（抽屉内有完整工具菜单）。 -->
        <nav v-if="!drawerMode" class="mobar mobar--tasks" aria-label="任务切换与快捷操作">
          <button
            type="button"
            class="mobar__tab"
            :class="{ 'is-active': taskMode === 'listen' }"
            :aria-current="taskMode === 'listen' ? 'page' : undefined"
            data-task="listen"
            @click="switchTask('listen')"
          >
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <path d="M4 13.5a8 8 0 0 1 16 0" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
              <rect x="3" y="13" width="4" height="6.5" rx="2" fill="none" stroke="currentColor" stroke-width="1.8" />
              <rect x="17" y="13" width="4" height="6.5" rx="2" fill="none" stroke="currentColor" stroke-width="1.8" />
            </svg>
            <span>听</span>
          </button>
          <button
            type="button"
            class="mobar__tab"
            :class="{ 'is-active': taskMode === 'speak' }"
            :aria-current="taskMode === 'speak' ? 'page' : undefined"
            data-task="speak"
            @click="switchTask('speak')"
          >
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <path d="M4 6.5h16v9.2H9.2L5 19v-3.3H4z" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" />
              <path d="M8 10h8M8 12.6h5" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" />
            </svg>
            <span>说</span>
          </button>
          <button
            class="mobar__btn mobar__btn--main mobar__record"
            type="button"
            :disabled="consent !== 'agreed' || mustChangePassword || recState === 'processing'"
            :aria-label="recordTitle"
            @click="onFabRecord"
          >
            <SoundWave v-if="recState === 'recording'" :bars-count="5" size="xs" />
            <svg v-else viewBox="0 0 24 24" aria-hidden="true">
              <rect x="9" y="3" width="6" height="11" rx="3" />
              <path d="M5.5 11a6.5 6.5 0 0 0 13 0M12 17.5V21" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
            </svg>
            <span class="mobar__record-label">{{ recState === 'recording' ? '录音中' : recState === 'processing' ? '识别中' : '录音' }}</span>
          </button>
          <button
            type="button"
            class="mobar__tab"
            :class="{ 'is-active': taskMode === 'study' }"
            :aria-current="taskMode === 'study' ? 'page' : undefined"
            data-task="study"
            @click="switchTask('study')"
          >
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <path d="M3 5.5 12 3l9 2.5-9 2.5z" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" />
              <path d="M7 7.2V12c0 1.4 2.2 2.6 5 2.6s5-1.2 5-2.6V7.2" fill="none" stroke="currentColor" stroke-width="1.8" />
            </svg>
            <span>学</span>
          </button>
          <button type="button" class="mobar__tab mobar__tab--tools" @click="openDrawer('tools', $event)">
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <rect x="3.5" y="3.5" width="7" height="7" rx="1.8" fill="none" stroke="currentColor" stroke-width="1.8" />
              <rect x="13.5" y="3.5" width="7" height="7" rx="1.8" fill="none" stroke="currentColor" stroke-width="1.8" />
              <rect x="3.5" y="13.5" width="7" height="7" rx="1.8" fill="none" stroke="currentColor" stroke-width="1.8" />
              <rect x="13.5" y="13.5" width="7" height="7" rx="1.8" fill="none" stroke="currentColor" stroke-width="1.8" />
            </svg>
            <span>工具</span>
          </button>
        </nav>

        <!-- 紧急求助常驻红色 FAB（V4.4 独立于五槽栏，任何任务下一键可达）。
             保留 mobar__btn--sos 钩子类，审计脚本据此测量触控尺寸；
             抽屉打开时由工具菜单内的红色紧急入口承接。 -->
        <button
          type="button"
          class="mobar__sos-fab mobar__btn--sos"
          aria-label="打开紧急沟通卡"
          @click="emergencyOpen = true"
        >
          <svg viewBox="0 0 24 24" aria-hidden="true">
            <path d="M12 3.4 21.4 20H2.6L12 3.4Z" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linejoin="round" />
            <path d="M12 10v4.1" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
            <circle cx="12" cy="17.1" r="1.15" fill="currentColor" stroke="none" />
          </svg>
        </button>

        <!-- 全高抽屉：场景剧本 / 我的词库 / 历史记录共用一套容器。
             顶栏点哪个就显示哪个，避免维护三套几乎一样的浮层。
             原来的右下角悬浮按钮已撤下——历史记录现在在顶栏有固定入口，
             不再需要靠一个不显眼的玻璃圆钮藏着。 -->
        <div v-if="drawerMode" class="drawer">
          <div class="drawer__mask" @click="closeDrawer"></div>
          <aside
            id="drawer-panel"
            ref="drawerEl"
            class="drawer__panel"
            role="dialog"
            aria-modal="true"
            aria-flowto="drawer-content"
            :aria-label="drawerTitle"
            @keydown="onDrawerTrapFocus"
          >
            <header class="drawer__head">
              <h2 class="drawer__title">{{ drawerTitle }}</h2>
              <button class="drawer__close" type="button" aria-label="关闭面板" @click="closeDrawer">
                <svg viewBox="0 0 24 24" aria-hidden="true">
                  <path d="M6 6l12 12M18 6L6 18" />
                </svg>
              </button>
            </header>

            <div id="drawer-content" class="drawer__body">
              <!-- 抽屉内导航：抽屉是模态层，打开后顶栏不可点，
                   若不给切换入口，用户想看另一个板块就得先关闭再开。
                   这里让三个板块在抽屉内直接互切。 -->
              <nav class="drawer__tabs" role="tablist" aria-label="面板内容">
                <button
                  class="drawer__tab"
                  role="tab"
                  type="button"
                  :aria-selected="drawerMode === 'tools'"
                  @click="drawerMode = 'tools'"
                >
                  全部工具
                </button>
                <button
                  v-for="tab in DRAWER_TABS"
                  :key="tab.key"
                  class="drawer__tab"
                  role="tab"
                  type="button"
                  :aria-selected="drawerMode === tab.key"
                  @click="drawerMode = tab.key"
                >
                  {{ tab.label }}
                </button>
              </nav>

              <!-- V4.4 工具箱菜单：剧本/词库/历史 + 电话护航/求助短语/紧急求助统一收口。
                   手机底部「工具」槽打开的就是这一页。 -->
              <div v-if="drawerMode === 'tools'" class="tools-menu" role="menu" aria-label="工具箱">
                <button type="button" class="tools-menu__item" role="menuitem" @click="openToolsItem('playbook')">
                  <span class="tools-menu__icon" aria-hidden="true">
                    <svg viewBox="0 0 24 24">
                      <path d="M4 5.6A2.6 2.6 0 0 1 6.6 3H20v14.6H6.6A2.6 2.6 0 0 0 4 20.2z" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" />
                      <path d="M4 20.2A2.6 2.6 0 0 1 6.6 17.6H20V21H6.6A2.6 2.6 0 0 1 4 18.4z" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" />
                    </svg>
                  </span>
                  <span class="tools-menu__text">
                    <strong>场景剧本</strong>
                    <small>就医、购物、出行等场景的现成话术</small>
                  </span>
                  <span class="tools-menu__arrow" aria-hidden="true">›</span>
                </button>

                <button type="button" class="tools-menu__item" role="menuitem" @click="openToolsItem('terms')">
                  <span class="tools-menu__icon" aria-hidden="true">
                    <svg viewBox="0 0 24 24">
                      <path d="M5 5h14M5 10h14M5 15h9M5 19h6" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
                    </svg>
                  </span>
                  <span class="tools-menu__text">
                    <strong>我的词库</strong>
                    <small>专业术语、常用句与自定义说法</small>
                  </span>
                  <span class="tools-menu__arrow" aria-hidden="true">›</span>
                </button>

                <button type="button" class="tools-menu__item" role="menuitem" @click="openToolsItem('history')">
                  <span class="tools-menu__icon" aria-hidden="true">
                    <svg viewBox="0 0 24 24">
                      <circle cx="12" cy="12" r="8.2" fill="none" stroke="currentColor" stroke-width="1.8" />
                      <path d="M12 7.6V12l3 2" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
                    </svg>
                  </span>
                  <span class="tools-menu__text">
                    <strong>历史记录</strong>
                    <small>回看历次沟通、回放与 AI 建议</small>
                  </span>
                  <span class="tools-menu__arrow" aria-hidden="true">›</span>
                </button>

                <button type="button" class="tools-menu__item" role="menuitem" @click="openToolsItem('vision')">
                  <span class="tools-menu__icon" aria-hidden="true">
                    <svg viewBox="0 0 24 24">
                      <path d="M4 8h3l2-2.5h6L17 8h3v11H4z" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" />
                      <circle cx="12" cy="13.5" r="3.2" fill="none" stroke="currentColor" stroke-width="1.8" />
                    </svg>
                  </span>
                  <span class="tools-menu__text">
                    <strong>拍照读药 / 读单据</strong>
                    <small>拍药盒、说明书或单据，大字整理并朗读</small>
                  </span>
                  <span class="tools-menu__arrow" aria-hidden="true">›</span>
                </button>

                <button type="button" class="tools-menu__item" role="menuitem" @click="openToolsItem('translate')">
                  <span class="tools-menu__icon" aria-hidden="true">
                    <svg viewBox="0 0 24 24">
                      <path d="M4 5h7M7.5 3v2c0 4-1.8 7-5 8.5" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" />
                      <path d="M5 9c1.6 2.6 4 4.6 7 5.5" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" />
                      <path d="M13 20l3.5-9 3.5 9M14.3 16.5h4.4" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" />
                    </svg>
                  </span>
                  <span class="tools-menu__text">
                    <strong>面对面翻译</strong>
                    <small>外语译成中文并朗读，也支持中文译外语</small>
                  </span>
                  <span class="tools-menu__arrow" aria-hidden="true">›</span>
                </button>

                <button type="button" class="tools-menu__item" role="menuitem" @click="openToolsItem('escort')">
                  <span class="tools-menu__icon" aria-hidden="true">
                    <svg viewBox="0 0 24 24">
                      <path d="M6.6 3.5h3l1.4 4-2 1.5a12.2 12.2 0 0 0 5.5 5.5l1.5-2 4 1.4v3a2 2 0 0 1-2.2 2A16 16 0 0 1 4.6 5.7 2 2 0 0 1 6.6 3.5z" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" />
                    </svg>
                  </span>
                  <span class="tools-menu__text">
                    <strong>电话护航</strong>
                    <small>拨打前预演、通话中协助、挂机后整理</small>
                  </span>
                  <span class="tools-menu__arrow" aria-hidden="true">›</span>
                </button>

                <button type="button" class="tools-menu__item" role="menuitem" @click="openToolsItem('quickhelp')">
                  <span class="tools-menu__icon" aria-hidden="true">
                    <svg viewBox="0 0 24 24">
                      <path d="M4 6.5h16v9.2H9.2L5 19v-3.3H4z" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" />
                      <path d="M9.2 10.2a2.8 2.8 0 1 1 3.8 2.6c-.7.3-1 .8-1 1.5M12 16.8h.01" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" />
                    </svg>
                  </span>
                  <span class="tools-menu__text">
                    <strong>求助短语</strong>
                    <small>大字展示常用求助句，一键朗读</small>
                  </span>
                  <span class="tools-menu__arrow" aria-hidden="true">›</span>
                </button>

                <button type="button" class="tools-menu__item tools-menu__item--danger" role="menuitem" @click="openToolsItem('emergency')">
                  <span class="tools-menu__icon" aria-hidden="true">
                    <svg viewBox="0 0 24 24">
                      <path d="M12 3.4 21.4 20H2.6L12 3.4Z" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linejoin="round" />
                      <path d="M12 10v4.1" stroke="currentColor" stroke-width="2" stroke-linecap="round" />
                      <circle cx="12" cy="17.1" r="1.15" fill="currentColor" stroke="none" />
                    </svg>
                  </span>
                  <span class="tools-menu__text">
                    <strong>紧急求助</strong>
                    <small>全屏紧急沟通卡、短信报警与无声求助</small>
                  </span>
                  <span class="tools-menu__arrow" aria-hidden="true">›</span>
                </button>
              </div>

              <PlaybookPanel
                v-else-if="drawerMode === 'playbook'"
                :scene="context.scene"
                :history-text="sceneHistoryText"
                @adopt="onAdoptFromDrawer"
              />
              <TermManager v-else-if="drawerMode === 'terms'" />
              <HistoryList
                v-else-if="drawerMode === 'history'"
                :items="historyItems"
                :loading="historyLoading"
                :active-id="activeId"
                :coach="coachResult"
                @select="onSelectHistoryFromDrawer"
                @refresh="loadHistory"
                @search="onSearchHistory"
                @delete="onDeleteHistory"
              />
              <VisionReader v-else-if="drawerMode === 'vision'" />
              <TranslatePanel v-else-if="drawerMode === 'translate'" :source-text="transcript" />
            </div>
          </aside>
        </div>
      </template>
    </template>

    <!-- 全局轻提示：所有「静默完成」的操作在这里给出反馈。
         放在根节点最后，fixed 定位，不参与布局也不挡点击。 -->
    <ToastHost />
    <!-- 全局确认框：取代 window.confirm，与系统设计语言一致 -->
    <ConfirmHost />

    <!-- 紧急沟通卡：全屏高对比大字，断网也能打开（本机缓存优先） -->
    <EmergencyCard v-model:open="emergencyOpen" />
    <QuickHelp v-model:open="quickHelpOpen" />

    <!-- 知情同意 / 隐私说明弹窗 -->
    <ConsentDialog
      v-if="showConsent"
      :review-only="consent === 'agreed'"
      @agree="agreeConsent"
      @decline="declineConsent"
      @close="showConsent = false"
    />

    <!-- 首次使用引导（三步上手），可在顶栏随时重新打开 -->
    <OnboardingGuide v-if="showGuide" @close="closeGuide" />
  </div>
</template>

<script setup>
import { computed, defineAsyncComponent, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import RecorderPanel from './components/RecorderPanel.vue'
import SummaryCards from './components/SummaryCards.vue'
import TalkBackPanel from './components/TalkBackPanel.vue'
// V4.6：历史记录仅在抽屉中打开，改为异步 chunk，减小首屏 JS 体积
const loadHistoryList = () => import('./components/HistoryList.vue')
const HistoryList = defineAsyncComponent(loadHistoryList)
import ConsentDialog from './components/ConsentDialog.vue'
import OnboardingGuide from './components/OnboardingGuide.vue'
import BrandMark from './components/BrandMark.vue'
import SoundWave from './components/SoundWave.vue'
import AuthPanel from './components/AuthPanel.vue'
import AccountBar from './components/AccountBar.vue'
// V4.6：管理台仅管理员可见，异步拆包（源码 32KB，不占普通用户首屏）
const AdminDashboard = defineAsyncComponent(() => import('./components/AdminDashboard.vue'))
import ShareCard from './components/ShareCard.vue'
import { BRAND } from './data/brand.js'
import { fetchHistory, deleteRecord, confirmRecord } from './api/communication.js'
import { fetchProfile, logout as apiLogout } from './api/auth.js'
import { toUserMessage } from './utils/safeMessage.js'
import ToastHost from './components/ToastHost.vue'
import ConfirmHost from './components/ConfirmHost.vue'
import { confirmDialog } from './composables/useConfirm.js'
import { toastError, toastInfo, toastSuccess, toastWarn } from './composables/useToast.js'
import ContextBar from './components/ContextBar.vue'
import ConversationBar from './components/ConversationBar.vue'
// V4.6：词库/剧本/视觉朗读/翻译均为抽屉内低频面板，按需加载独立 chunk
const loadTermManager = () => import('./components/TermManager.vue')
const TermManager = defineAsyncComponent(loadTermManager)
import CorrectionNote from './components/CorrectionNote.vue'
const loadPlaybookPanel = () => import('./components/PlaybookPanel.vue')
const PlaybookPanel = defineAsyncComponent(loadPlaybookPanel)
const VisionReader = defineAsyncComponent(() => import('./components/VisionReader.vue'))
const TranslatePanel = defineAsyncComponent(() => import('./components/TranslatePanel.vue'))
import CoachPanel from './components/CoachPanel.vue'
import CallEscortPanel from './components/CallEscortPanel.vue'
import StudyPanel from './components/StudyPanel.vue'
import { handoffToStudy } from './utils/studyHandoff.js'
import ChecklistPanel from './components/ChecklistPanel.vue'
import TranscriptTimeline from './components/TranscriptTimeline.vue'
import EmergencyCard from './components/EmergencyCard.vue'
import QuickHelp from './components/QuickHelp.vue'
import { currentConversation, closeConversation, listConversations, conversationRecords } from './api/extension.js'

/** 知情同意的本地存储键；改动说明内容时可升版本号以重新征询 */
const CONSENT_KEY = 'ha_consent_v1'

/** 登录用户信息的本地缓存键（后端以 Session 为准，此缓存仅用于避免首屏闪烁） */
const AUTH_KEY = 'ha_user_v1'

/** 首次使用引导的本地存储键；引导文案有较大改动时可升版本号以重新提示 */
const GUIDE_KEY = 'ha_guide_v1'

/** 大字模式的本地存储键 */
const FOCUS_MODE_KEY = 'ha_focus_mode_v1'

/** 当前展示的识别原文 */
const transcript = ref('')

/** 录音状态：idle | recording | processing。由录音面板上报，驱动顶栏快捷按钮 */
const recState = ref('idle')
/** 当前展示的摘要对象 */
const summary = ref(null)
/** 当前高亮的记录ID */
const activeId = ref(null)
/** 当前记录的对方确认结果（F2）：YES / NO / PARTIAL，空串表示未确认 */
const confirmResult = ref('')

const historyItems = ref([])
const historyLoading = ref(false)
/** 当前历史搜索关键词（空串表示不筛选） */
const historyKeyword = ref('')
const globalError = ref('')

/**
 * 当前场景的历史文本：把该场景最近若干条记录的原文与摘要拼成一段，
 * 供「必问清单」按相关性排序——你最近反复问到的类型会被顶到前面。
 *
 * 只取当前场景的记录：用会话表把 conversationId 映射到 scene，
 * 避免把购物场景的问题混进就医清单。
 * 记录数上限 60 条：再多也不会让排序更准，只会拖慢首屏。
 */
const sceneHistoryText = computed(() => {
  const scene = context.value.scene
  const ids = new Set(
    convList.value.filter((c) => c.scene === scene).map((c) => c.id)
  )
  const parts = []
  for (const item of historyItems.value.slice(0, 60)) {
    // 会话列表还没加载出来时不做场景过滤，先按全部历史统计
    if (ids.size && !ids.has(item.conversationId)) continue
    if (item.transcript) parts.push(item.transcript)
    const s = parseSummary(item.summaryJson)
    if (s) {
      if (s.key_request) parts.push(s.key_request)
      if (Array.isArray(s.todos)) parts.push(s.todos.join(' '))
    }
  }
  return parts.join('\n')
})

/** 「我说给对方听」输入框内容；由 App 持有，便于把回复建议「采用」进来 */
const talkDraft = ref('')

/**
 * 表达预测用的上文：当前会话最近 3 轮的核心诉求。
 *
 * 只取 key_request —— 那是识别阶段已经抽好的结论，短、可直接朗读，
 * 拼进候选句时不需要再做任何推断，也就不会编造。
 */
const talkRecentPoints = computed(() => {
  const points = []
  for (const r of sessionRecords.value.slice(-3)) {
    const s = parseSummary(r.summaryJson)
    const point = s && s.key_request ? String(s.key_request).trim() : ''
    if (point && !points.includes(point)) points.push(point)
  }
  return points
})
/** 「我说给对方听」面板 DOM 引用（采用建议后滚动定位） */
const talkPanelEl = ref(null)
/** 「我说给对方听」组件实例引用（用于聚焦输入框） */
const talkPanel = ref(null)
/** 要点面板 DOM 引用（录音完成后自动滚入视野） */
const summaryEl = ref(null)
/** 录音面板 DOM 引用（顶栏快捷入口滚动定位） */
const recordPanelEl = ref(null)

/** 历史记录抽屉：是否展开 */
/** 抽屉当前展示的内容：null(关闭) | playbook(场景剧本) | terms(我的词库) | history(历史记录) */
const drawerMode = ref(null)
/** 紧急沟通卡是否全屏展开 */
const emergencyOpen = ref(false)
/** F6 求助短语弹窗开关 */
const quickHelpOpen = ref(false)/** 抽屉面板 DOM 引用（打开后聚焦关闭按钮） */
const drawerEl = ref(null)
/** 触发抽屉的顶栏按钮（关闭后把焦点还回去，键盘用户不至于迷失） */
const drawerTriggerEl = ref(null)
/** 应用根容器：抽屉打开时用它把背景内容设为 inert */
const appEl = ref(null)

/* ===================== V4.4 专注工作台：任务模式状态 ===================== */
/**
 * 一级任务模式：listen(听对方说) | speak(我说给对方听) | study(学习护航)。
 * 手机/平板据此互斥显示工作区；桌面 ≥1024 默认保留左听右说双栏，
 * 另由 laneFocus 控制「专注当前栏」单栏模式。
 * 注意：focusMode 命名已被「大字模式」占用，桌面栏专注状态特意命名为 laneFocus。
 */
const TASK_MODE_KEY = 'ha_task_v1'
const TASK_MODES = ['listen', 'speak', 'study']
const taskMode = ref('listen')
/** 桌面端「专注当前栏」开关（仅 ≥1024 生效，不持久化） */
const laneFocus = ref(false)
/** 当前是否处于桌面双栏视口（matchMedia 实时驱动） */
const isDesktop = ref(false)
let desktopMq = null
/** 任务切换条根元素：手机底部任务栏切换后平滑回到任务条位置 */
const taskBarEl = ref(null)

/** 抽屉内可聚焦元素的选择器 */
const FOCUSABLE_SELECTOR = [
  'a[href]',
  'button:not([disabled])',
  'input:not([disabled])',
  'select:not([disabled])',
  'textarea:not([disabled])',
  '[tabindex]:not([tabindex="-1"])'
].join(',')

/**
 * 抽屉打开时把背景内容设为 inert。
 *
 * 抽屉是 aria-modal 的模态层，若背景仍可聚焦，
 * 键盘用户 Tab 出抽屉后会掉进看不见的面板里；
 * 读屏软件也会把背景内容一起念出来。
 */
function setBackgroundInert (on) {
  if (!appEl.value) return
  appEl.value.querySelectorAll(':scope > *').forEach((el) => {
    if (el.classList.contains('drawer')) return
    if (on) el.setAttribute('inert', '')
    else el.removeAttribute('inert')
  })
}

/** 取容器内当前可见的可聚焦元素 */
function getFocusable (root) {
  if (!root) return []
  return Array.from(root.querySelectorAll(FOCUSABLE_SELECTOR))
    .filter((el) => el.getClientRects().length > 0)
}

/**
 * 抽屉内的 Tab 循环。
 * 焦点在最后一个元素上再按 Tab 应回到第一个，Shift+Tab 反之；
 * 焦点意外落在抽屉外时，下一次 Tab 直接把它拉回抽屉。
 */
function onDrawerTrapFocus (e) {
  if (e.key !== 'Tab' || !drawerMode.value) return
  const panel = drawerEl.value
  if (!panel) return
  const focusables = getFocusable(panel)
  if (!focusables.length) {
    e.preventDefault()
    return
  }
  const first = focusables[0]
  const last = focusables[focusables.length - 1]
  const current = document.activeElement
  const inside = panel.contains(current)
  if (e.shiftKey) {
    if (!inside || current === first) {
      e.preventDefault()
      last.focus()
    }
  } else if (!inside || current === last) {
    e.preventDefault()
    first.focus()
  }
}

const DRAWER_TABS = [
  { key: 'playbook', label: '场景剧本' },
  { key: 'terms', label: '我的词库' },
  { key: 'history', label: '历史记录' }
]

const DRAWER_TITLES = {
  ...Object.fromEntries(DRAWER_TABS.map((t) => [t.key, t.label])),
  vision: '拍照读药 / 读单据',
  translate: '面对面翻译'
}

const drawerTitle = computed(() => (drawerMode.value === 'tools' ? '工具箱' : DRAWER_TITLES[drawerMode.value] || ''))

/** 打开抽屉并把焦点移入 */
async function openDrawer (mode, event) {
  drawerMode.value = mode
  if (event && event.currentTarget) drawerTriggerEl.value = event.currentTarget
  await nextTick()
  // 背景先锁住，再把焦点送进抽屉
  setBackgroundInert(true)
  drawerEl.value?.querySelector('.drawer__close')?.focus()
}

/** 关闭抽屉并把焦点还给触发它的顶栏按钮 */
function closeDrawer () {
  drawerMode.value = null
  // 先解锁背景，触发按钮才能重新获得焦点
  setBackgroundInert(false)
  nextTick(() => drawerTriggerEl.value?.focus())
}

/* ===================== V4.4 任务切换 / 工具菜单动作 ===================== */

/** 读取上次使用的任务模式（非法值或隐私模式异常时安全回退 listen） */
function restoreTaskMode () {
  try {
    const saved = localStorage.getItem(TASK_MODE_KEY)
    if (TASK_MODES.includes(saved)) taskMode.value = saved
  } catch (e) { /* localStorage 不可用时保持默认 listen */ }
}

/**
 * 切换一级任务。
 * @param {'listen'|'speak'|'study'} task 目标任务
 * @param {{ scroll?: boolean }} [opts] scroll=false 时不回滚（供录音 FAB 衔接自身滚动）
 */
function switchTask (task, opts = {}) {
  if (!TASK_MODES.includes(task)) return
  taskMode.value = task
  try { localStorage.setItem(TASK_MODE_KEY, task) } catch (e) { /* 持久化失败不影响使用 */ }
  // 手机/平板工作区是互斥单栏：从旧任务深处切到新任务时，平滑回到工作区顶部，
  // 避免停在新任务的中段位置。手机端顶部任务条隐藏，锚点取实际可见的工作区。
  // 桌面双栏不滚动。
  if (opts.scroll !== false && !isDesktop.value) {
    nextTick(() => {
      const root = appEl.value
      const target = taskMode.value === 'study'
        ? root?.querySelector('.study-workspace')
        : root?.querySelector('.work')
      target?.scrollIntoView({ behavior: 'smooth', block: 'start' })
    })
  }
}

/** 手机底部中央录音键：先确保处于「听」任务（录音面板所在栏），再走既有滚动+聚焦 */
function onFabRecord () {
  switchTask('listen', { scroll: false })
  jumpToRecord()
}

/**
 * 工具抽屉菜单动作：
 * playbook/terms/history 在抽屉内切页；
 * escort 关抽屉后进入「说」任务并激活电话护航页签；
 * quickhelp/emergency 关抽屉后打开对应全局浮层。
 */
function openToolsItem (key) {
  if (key === 'playbook' || key === 'terms' || key === 'history' || key === 'vision' || key === 'translate') {
    drawerMode.value = key
    return
  }
  closeDrawer()
  if (key === 'escort') {
    switchTask('speak', { scroll: false })
    outputTab.value = 'escort'
  } else if (key === 'quickhelp') {
    quickHelpOpen.value = true
  } else if (key === 'emergency') {
    emergencyOpen.value = true
  }
}

/** matchMedia 变化：同步桌面标志；缩回窄屏时退出桌面专注态，避免残留单列 */
function onDesktopMqChange (event) {
  isDesktop.value = !!event.matches
  if (!isDesktop.value) laneFocus.value = false
}

/** 抽屉里选中一条记录：回显后收起抽屉，直接看到结果 */
function onSelectHistoryFromDrawer (item) {
  onSelectHistory(item)
  closeDrawer()
}

/** 抽屉里采用一条话术：写进「我说给对方听」，收起抽屉并聚焦过去 */
async function onAdoptFromDrawer (text) {
  talkDraft.value = text
  closeDrawer()
  await nextTick()
  talkPanel.value?.focusInput()
}

/**
 * 全局 Esc：抽屉开着时先关抽屉（避免一次 Esc 同时穿透两层）；
 * 抽屉未开且大字模式开着时，Esc 等同点击「返回标准版」。
 */
function onDrawerKeydown (e) {
  if (e.key !== 'Escape') return
  if (drawerMode.value) {
    closeDrawer()
    return
  }
  if (focusMode.value) toggleFocusMode()
}

/** 沟通记录总数（仅在未筛选时统计，用于个人中心使用概览） */
const totalRecords = ref(0)
/** 最近一次沟通时间（未筛选时的第一条） */
const lastUsedAt = ref('')

/** 同意状态：agreed(已同意) | declined(已拒绝) | unknown(尚未表态，首次进入) */
const consent = ref('unknown')
const showConsent = ref(false)
/** 是否展示首次使用引导 */
const showGuide = ref(false)

/** 是否正在管理员后台（与用户端界面互斥） */
const adminMode = ref(false)
/** 当前登录用户 {userId, username, createdAt}；null 表示未登录 */
const auth = ref(null)
/**
 * 是否必须先改密码。
 *
 * 初始账号的默认口令是写在初始化脚本里的公开信息，
 * 这类账号登录后必须先换成自己的口令才能继续使用（录音等功能在此之前保持关闭）。
 */
const mustChangePassword = computed(() => !!(auth.value && auth.value.mustChangePassword))

/** 录音按钮的悬浮说明：把「为什么不能录」说清楚，而不是让按钮灰着不说原因 */
const recordTitle = computed(() => {
  if (mustChangePassword.value) return '请先修改初始密码'
  if (consent.value !== 'agreed') return '请先阅读并同意隐私说明'
  // 录音中这颗按钮的点击行为是「滚到录音区」，不是「停止录音」。
  // 文案必须如实描述动作：说成"点击停止"会让读屏器用户误以为能一键停下。
  if (recState.value === 'recording') return '正在录音，前往录音区可停止'
  if (recState.value === 'processing') return '识别处理中，请稍候'
  return '开始录音'
})
/** 是否正在校验会话（首屏加载态） */
const authChecking = ref(true)

/** 当前沟通设置：场景（M1）与识别语种（M4），持久化到本地 */
const SETTINGS_KEY = 'ha_context_v1'
const context = ref({ scene: 'daily', language: 'MANDARIN', pickup: 'near' })
/** VAD 自动分段设置（M5） */
const vadEnabled = ref(false)
const vadSensitivity = ref('medium')
/** 当前会话（M1） */
const conversation = ref({ status: 'OPEN', turnCount: 0, title: '' })
const closingConv = ref(false)
/** 本次会话的全部沟通记录（用于「沟通回放」面板） */
const sessionRecords = ref([])
/** sessionRecords 所属的会话 ID；与当前会话不一致时只能全量重取 */
const sessionRecordsConvId = ref(null)
/** 用户的历史会话列表（供回放面板切换查看） */
const convList = ref([])
/**
 * 回放面板当前查看的会话 ID；null 表示跟随「本次沟通」。
 * 用于回看某次已经结束的沟通——那些记录不会出现在当前会话里。
 */
const viewConvId = ref(null)
/** 会话产物当前选中的标签：coach(沟通教练) | checklist(核对清单) */
const outputTab = ref('coach')
/** 教练指出的待落实事项；与核对清单共享，切换标签不丢 */
const coachMissed = ref([])
/** 完整教练建议：导出沟通档案时写入 */
const coachResult = ref(null)
/** 大字模式：只留「对方正在说的那句话」，字号放到最大 */
const focusMode = ref(false)
/** 本次结果的纠错与脱敏信息（M2/M3） */
const correctionsJson = ref('')
const maskedTypes = ref([])
const resultHasRaw = ref(false)

/** 切换大字模式，并把偏好记下来——这类设置用户只愿意设一次 */
function toggleFocusMode () {
  focusMode.value = !focusMode.value
  try {
    localStorage.setItem(FOCUS_MODE_KEY, focusMode.value ? '1' : '0')
  } catch (e) { /* 隐私模式下写入失败不影响使用 */ }
}

/**
 * 拉取本次会话的沟通记录，用于沟通回放。
 *
 * 同一会话内每完成一轮录音只需要取新增的那一条，不必把整场会话重拉一遍——
 * 听障用户往往在一个会话里聊很久，全量重取的代价会随轮次线性增长。
 *
 * @param {{incremental?:boolean}} opts incremental=true 时按已知游标增量拉取
 */
async function loadSessionRecords (opts = {}) {
  // 正在查看历史会话时，以选中的会话为准，而不是当前会话
  const id = viewConvId.value || (conversation.value && conversation.value.id)
  if (!id) {
    sessionRecords.value = []
    sessionRecordsConvId.value = null
    return
  }
  // 只有同一个会话、且手上已有记录时才能增量；换会话必须全量
  const canIncremental = !!opts.incremental &&
    sessionRecordsConvId.value === id &&
    sessionRecords.value.length > 0
  const afterId = canIncremental ? sessionRecords.value[sessionRecords.value.length - 1].id : null
  try {
    const records = await conversationRecords(id, afterId)
    const list = Array.isArray(records) ? records : []
    if (canIncremental) {
      // 服务端可能因并发返回重复项，按 id 去重后再追加
      const seen = new Set(sessionRecords.value.map((r) => r.id))
      const fresh = list.filter((r) => !seen.has(r.id))
      sessionRecords.value = [...sessionRecords.value, ...fresh]
    } else {
      sessionRecords.value = list
      sessionRecordsConvId.value = id
    }
  } catch (e) {
    // 回放面板不是核心链路，拉取失败时留空即可，不打断主流程。
    // 增量失败时保留已有内容——宁可少一轮也不能把整段脉络清空。
    if (!canIncremental) {
      sessionRecords.value = []
      sessionRecordsConvId.value = null
    }
  }
}

/** 「整理成学习笔记」需要至少 20 字转写：回放记录优先，其次当前回显的单条原文 */
const canSendToStudy = computed(() => {
  const fromRecords = sessionRecords.value
    .map((r) => (r.transcript || '').trim())
    .filter(Boolean)
    .join('\n')
  return fromRecords.length >= 20 || (transcript.value || '').trim().length >= 20
})

/**
 * 学习护航二期入口：把沟通回放里的整段转写合并后经 studyHandoff 交给 StudyPanel，
 * 同时切换到一级「学习护航」工作区（V4.4 前为右栏 tab）。
 * 不自动发请求——课堂稿可能需要先改标题/删闲聊。
 */
function sendSessionToStudy () {
  const fromRecords = sessionRecords.value
    .map((r) => (r.transcript || '').trim())
    .filter(Boolean)
    .join('\n')
  const text = fromRecords.length >= 20 ? fromRecords : (transcript.value || '')
  const ok = handoffToStudy(text, '', 'replay')
  if (!ok) {
    toastWarn('还没有足够的转写内容（至少 20 字），可以先录一段音，或在学习护航里直接粘贴课堂稿')
    return
  }
  switchTask('study', { scroll: false })
  toastSuccess('已把转写送入「学习护航」，确认内容后点击「生成课堂笔记」')
}

/** 教练给出的待落实事项：同步到核对清单面板 */
function onCoachMissed (list) {
  coachMissed.value = Array.isArray(list) ? list : []
}

/** 完整教练建议：导出沟通档案时一并写入 */
function onCoachResult (result) {
  coachResult.value = result && typeof result === 'object' ? result : null
}

/**
 * V4.6 手机端弹层滚动锁：抽屉 / 紧急卡 / 快捷帮助 / 隐私同意 / 新手引导
 * 任一全屏弹层打开时锁定背景滚动，关闭后恢复，避免手机上弹层背后的页面跟着滑动。
 */
const overlayOpen = computed(() => Boolean(
  drawerMode.value || emergencyOpen.value || quickHelpOpen.value || showConsent.value || showGuide.value
))
watch(overlayOpen, (open) => {
  document.body.style.overflow = open ? 'hidden' : ''
})

/**
 * V4.6 空闲预取高频抽屉 chunk（剧本 / 词库 / 历史），让第一次打开近乎零等待；
 * 省流模式或 2G 慢网下跳过，不与首屏和录音关键路径抢带宽。
 */
function prefetchDrawerChunks () {
  try {
    const conn = navigator.connection || navigator.mozConnection || navigator.webkitConnection
    if (conn && (conn.saveData || /(^|-)(2g|slow-2g)$/.test(conn.effectiveType || ''))) return
    const run = () => {
      loadPlaybookPanel()
      loadTermManager()
      loadHistoryList()
    }
    if (typeof window.requestIdleCallback === 'function') {
      window.requestIdleCallback(run, { timeout: 3500 })
    } else {
      window.setTimeout(run, 2200)
    }
  } catch (e) { /* 预取失败不影响按需加载 */ }
}

onMounted(() => {
  restoreContext()
  restoreFocusMode()
  restoreTaskMode()
  bootstrap()
  prefetchDrawerChunks()
  window.addEventListener('keydown', onDrawerKeydown)
  window.addEventListener('resize', updateSideSticky)
  // V4.4：桌面双栏断点用 matchMedia 实时跟踪（旋转/拖拽窗口都能正确退出专注态）
  if (typeof window.matchMedia === 'function') {
    desktopMq = window.matchMedia('(min-width: 1024px)')
    isDesktop.value = desktopMq.matches
    desktopMq.addEventListener('change', onDesktopMqChange)
  } else {
    isDesktop.value = window.innerWidth >= 1024
  }
  nextTick(updateSideSticky)
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onDrawerKeydown)
  window.removeEventListener('resize', updateSideSticky)
  if (desktopMq) desktopMq.removeEventListener('change', onDesktopMqChange)
  // V4.6：组件销毁时确保滚动锁被释放
  document.body.style.overflow = ''
})

/** 右栏是否吸顶（桌面双栏启用） */
const sideSticky = ref(false)

/**
 * 是否启用右栏吸顶：桌面双栏才启用。
 * 侧轨自身高度超过视口时由 CSS 的 max-height + overflow-y:auto 消化，
 * 不会出现「下半截被挡在视口外滚不到」的问题。
 */
function updateSideSticky () {
  sideSticky.value = window.innerWidth >= 1024
}

/** 读取大字模式偏好 */
function restoreFocusMode () {
  try {
    focusMode.value = localStorage.getItem(FOCUS_MODE_KEY) === '1'
  } catch (e) { /* 读取失败用默认关闭 */ }
}

/** 读取场景/语种/VAD 偏好 */
function restoreContext () {
  try {
    const saved = JSON.parse(localStorage.getItem(SETTINGS_KEY) || '{}')
    if (saved.scene) context.value.scene = saved.scene
    if (saved.language) context.value.language = saved.language
    if (saved.pickup) context.value.pickup = saved.pickup
    if (saved.vadEnabled != null) vadEnabled.value = saved.vadEnabled
    if (saved.vadSensitivity) vadSensitivity.value = saved.vadSensitivity
  } catch (e) { /* 解析失败用默认值 */ }
}

/** 场景/语种变化：持久化并同步当前会话场景 */
function onContextChange (next) {
  context.value = next
  persistContext()
  if (conversation.value.status === 'OPEN') refreshCurrentConversation()
}

function persistContext () {
  try {
    localStorage.setItem(SETTINGS_KEY, JSON.stringify({
      ...context.value,
      vadEnabled: vadEnabled.value,
      vadSensitivity: vadSensitivity.value
    }))
  } catch (e) { /* 隐私模式下忽略 */ }
}

function onVadChange () { persistContext() }

/** 拉取当前进行中会话 */
async function refreshCurrentConversation () {
  try {
    const prevId = conversation.value && conversation.value.id
    const conv = await currentConversation(context.value.scene)
    if (conv) conversation.value = conv
    // 会话可能已切换或新增，回放面板要跟着刷新：
    // 仍是同一条会话时只取新增记录，换了会话则整段重取。
    const sameConversation = !!(conv && prevId && conv.id === prevId)
    await loadSessionRecords({ incremental: sameConversation })
  } catch (e) {
    // 会话获取失败不阻断主流程，保留本地状态
  }
}

/**
 * 切换回放面板查看的会话。
 * 用户主动选了历史会话，就不要被后续的「刷新当前会话」抢走——
 * 否则正在回看的那次沟通会被无声地换掉。
 */
async function onViewConvChange () {
  await loadSessionRecords()
  // 换会话后原选中记录不再属于当前视图，清掉选中态避免高亮错位
  activeId.value = null
}

/** 会话下拉里的选项文字：主题 + 轮次，便于分辨 */
function convOptionLabel (c) {
  const title = (c.title || '').trim()
  const head = title || (c.status === 'OPEN' ? '进行中的沟通' : '未命名沟通')
  return c.turnCount ? `${head}（${c.turnCount} 轮）` : head
}

/**
 * 拉取会话列表，供回放面板切换查看。
 * 只取有轮次的会话——空会话没有记录可回看，列出来只是噪音。
 */
async function loadConvList () {
  try {
    const list = await listConversations()
    convList.value = (Array.isArray(list) ? list : [])
      .filter((c) => c && c.turnCount > 0)
      .sort((a, b) => String(b.startedAt || '').localeCompare(String(a.startedAt || '')))
  } catch (e) {
    convList.value = []
  }
}

/** 结束本次沟通，生成会话级摘要 */
async function onCloseConversation () {
  if (closingConv.value || !conversation.value.id) return
  closingConv.value = true
  try {
    const data = await closeConversation(conversation.value.id)
    if (data?.summaryJson) {
      conversation.value = { ...conversation.value, status: 'CLOSED', summary: data.summaryJson }
    }
    toastSuccess('本次沟通已结束，会话摘要已生成')
  } catch (e) {
    toastError(toUserMessage(e.message, '结束沟通失败，请稍后重试'))
  } finally {
    closingConv.value = false
  }
}

/** 开始新沟通：直接拉取新的 OPEN 会话 */
async function onNewConversation () {
  await refreshCurrentConversation()
  resetDisplay()
  correctionsJson.value = ''
  maskedTypes.value = []
  // 换会话后，教练给出的待落实事项已不适用于新会话
  coachMissed.value = []
  coachResult.value = null
}

/**
 * 启动流程：先用 /api/user/profile 校验服务端会话是否有效。
 * 有效则进入主界面并加载历史；无效（含未登录）则显示登录页。
 */
async function bootstrap () {
  try {
    const profile = await fetchProfile()
    auth.value = profile
    cacheUser(profile)
    initConsent()
    await Promise.all([loadHistory(), refreshCurrentConversation(), loadConvList()])
    if (consent.value === 'agreed') maybeShowGuide()
  } catch (e) {
    auth.value = null
    clearCachedUser()
  } finally {
    authChecking.value = false
  }
}

/** 初始化隐私同意状态：首次进入必须先阅读并同意，未同意前不允许录音 */
function initConsent () {
  if (localStorage.getItem(CONSENT_KEY) === 'agreed') {
    consent.value = 'agreed'
  } else {
    consent.value = 'unknown'
    showConsent.value = true
  }
}

/**
 * 首次使用引导：只在用户确实开始使用后弹一次。
 * 隐私说明还没同意时会先弹隐私弹窗，引导留到同意之后，避免两个弹窗叠在一起。
 */
function maybeShowGuide () {
  try {
    if (localStorage.getItem(GUIDE_KEY) !== 'seen') showGuide.value = true
  } catch (e) {
    // 隐私模式等场景下读取失败则不再打扰用户
  }
}

/** 关闭引导并永久记录，之后可从顶栏「使用引导」重新打开 */
function closeGuide () {
  showGuide.value = false
  try {
    localStorage.setItem(GUIDE_KEY, 'seen')
  } catch (e) {
    // 写入失败不影响本次使用
  }
}

/** 登录/注册成功回调：进入主界面 */
async function onAuthenticated (user) {
  auth.value = user
  cacheUser(user)
  resetDisplay()
  initConsent()
  await Promise.all([loadHistory(), refreshCurrentConversation(), loadConvList()])
}

/** 改密完成：解除「必须改密」限制，录音等核心功能随即恢复 */
function onPasswordChanged () {
  if (auth.value) auth.value = { ...auth.value, mustChangePassword: false }
}

/** 退出登录：服务端销毁会话 + 清理本地登录态与展示内容 */
async function onLogout () {
  await apiLogout()
  auth.value = null
  clearCachedUser()
  resetDisplay()
  historyItems.value = []
  historyKeyword.value = ''
  convList.value = []
  viewConvId.value = null
  coachMissed.value = []
  coachResult.value = null
  showConsent.value = false
  // 退出登录时一并退出大字模式，避免下一账号停留在放大视图
  if (focusMode.value) toggleFocusMode()
}

/** 清空中间栏展示的原文与摘要 */
function resetDisplay () {
  transcript.value = ''
  summary.value = null
  activeId.value = null
  confirmResult.value = ''
}

function cacheUser (u) {
  try {
    localStorage.setItem(AUTH_KEY, JSON.stringify(u))
  } catch (e) {
    // 隐私模式等场景下写入失败可忽略
  }
}

function clearCachedUser () {
  localStorage.removeItem(AUTH_KEY)
}

/** 同意：记录到本地，之后不再重复弹窗；随后按需展示首次引导 */
function agreeConsent () {
  consent.value = 'agreed'
  localStorage.setItem(CONSENT_KEY, 'agreed')
  showConsent.value = false
  maybeShowGuide()
}

/** 拒绝：清除记录，停用录音，可随时重新查看并同意 */
function declineConsent () {
  consent.value = 'declined'
  localStorage.removeItem(CONSENT_KEY)
  showConsent.value = false
}

/** 录音 → 识别成功：展示结果并刷新历史 */
async function onSuccess (data) {
  transcript.value = data.transcript || ''
  summary.value = parseSummary(data.summaryJson)
  activeId.value = data.recordId ?? null
  // 新一轮识别出来的记录尚未确认，先清空上一轮的确认状态
  confirmResult.value = ''
  // M2/M3：保存纠错记录与脱敏提示，供 CorrectionNote 展示
  correctionsJson.value = data.correctionsJson || '[]'
  maskedTypes.value = Array.isArray(data.maskedTypes) ? data.maskedTypes : []
  resultHasRaw.value = !!(data.hasRaw ?? data.rawText)
  loadHistory()
  refreshCurrentConversation()
  loadConvList()
  // 给一个明确的「已完成」信号：录音结束后用户最需要知道的就是「识别好了没有」
  if (transcript.value) {
    toastSuccess('识别完成，要点已整理')
  } else {
    toastWarn('这段音频没有识别到内容，可以再说一次')
  }
  // 识别完成后，把要点面板平滑滚入视野（已在视野内则不做多余滚动）
  await nextTick()
  summaryEl.value?.scrollIntoView({ behavior: 'smooth', block: 'nearest' })
}

/**
 * 顶栏录音快捷入口：滚到录音面板并把焦点交给主按钮。
 * 只滚动不够——键盘用户还需要焦点真的落到按钮上才能按空格开始。
 */
async function jumpToRecord () {
  await nextTick()
  recordPanelEl.value?.scrollIntoView({ behavior: 'smooth', block: 'center' })
  const btn = recordPanelEl.value?.querySelector('.btn--main')
  if (btn) {
    btn.focus({ preventScroll: true })
  }
}

/** 点击历史记录：回显该条的原文与摘要 */
function onSelectHistory (item) {
  transcript.value = item.transcript || ''
  summary.value = parseSummary(item.summaryJson)
  activeId.value = item.id
  // F2：回显该条已存档的确认结果；老记录没有该字段，按「未确认」处理
  confirmResult.value = item.confirmResult || ''
}

/**
 * F2 一键确认闭环：把对方的「是 / 否 / 部分」写回这条记录。
 * 先更新界面再等接口——对方按下去必须立刻有反馈，
 * 失败时回滚并在 Toast 里说明，避免界面上显示了一个没存进去的结论。
 */
async function onConfirmRecord (result) {
  const id = activeId.value
  if (!id) return
  const prev = confirmResult.value
  confirmResult.value = result
  try {
    const data = await confirmRecord(id, result)
    confirmResult.value = (data && data.confirmResult) || result
    // 列表里的徽标同步，避免主区和历史列表两处不一致
    const item = historyItems.value.find((it) => it.id === id)
    if (item) item.confirmResult = confirmResult.value
    toastSuccess('已记录对方的确认结果')
  } catch (e) {
    confirmResult.value = prev
    toastError(toUserMessage(e.message, '确认失败，请重试'))
  }
}

/** 「采用」某条回复建议：写进「我说给对方听」，并滚动聚焦到那里 */
async function onAdoptReply (text) {
  talkDraft.value = text
  await nextTick()
  talkPanelEl.value?.scrollIntoView({ behavior: 'smooth', block: 'center' })
  talkPanel.value?.focusInput()
  toastInfo('已填入「我说给对方听」，可直接朗读或修改')
}

/** 拉取当前登录用户的历史列表（后端已按时间倒序） */
async function loadHistory () {
  if (!auth.value) return
  historyLoading.value = true
  try {
    historyItems.value = await fetchHistory(historyKeyword.value)
    // 未筛选时的列表即全量记录，可据此统计使用概览
    if (!historyKeyword.value) {
      totalRecords.value = historyItems.value.length
      lastUsedAt.value = historyItems.value.length ? historyItems.value[0].createdAt : ''
    }
    globalError.value = ''
  } catch (e) {
    globalError.value = toUserMessage(e.message)
  } finally {
    historyLoading.value = false
  }
}

/** 搜索：记录关键词后重新拉取（板块三 · 搜索记录） */
function onSearchHistory (keyword) {
  historyKeyword.value = keyword || ''
  loadHistory()
}

/** 删除记录：二次确认 → 调用接口 → 刷新列表（板块三 · 删除记录） */
async function onDeleteHistory (item) {
  const label = item.createdAt ? String(item.createdAt).slice(0, 16).replace('T', ' ') : ''
  const ok = await confirmDialog({
    title: '删除这条记录',
    message: `确定删除 ${label} 的这条记录吗？`,
    detail: '删除后不可恢复，也不会再出现在导出的档案里。',
    confirmText: '删除',
    tone: 'danger'
  })
  if (!ok) return
  try {
    await deleteRecord(item.id)
    if (activeId.value === item.id) resetDisplay()
    await loadHistory()
    toastSuccess('记录已删除')
  } catch (e) {
    toastError(toUserMessage(e.message, '删除失败，请稍后重试'))
  }
}

/** summaryJson 是 JSON 字符串，需前端解析；解析失败降级为 null */
function parseSummary (json) {
  if (!json) return null
  if (typeof json === 'object') return json
  try {
    return JSON.parse(json)
  } catch (e) {
    return null
  }
}
</script>

<style scoped lang="scss">
.app {
  display: flex;
  flex-direction: column;
  gap: 26px;
  min-height: 100vh;
  padding: 0 clamp(20px, 4vw, 68px) 56px;
  max-width: 1560px;
  margin: 0 auto;
}

/* ============================================================
   顶栏：杂志式页眉 —— 上下两道规则线，内容不装进卡片
   ============================================================ */
/* ============================================================
   顶栏：一张浮起的圆角白卡
   ------------------------------------------------------------
   原来是「顶边一条 2px 墨线 + 一条分隔线」的报纸式刊头：
   两端方角，横向一刀切到底。用户明确说「边角不要那么锋利」，
   这里改成与工作台面板同一套语言——白底、圆角、极轻投影，
   整页的圆角半径从此只有两档（14 面板 / 20 顶栏）。
   ============================================================ */
.app-header {
  display: flex;
  align-items: center;
  justify-content: flex-start;
  gap: 20px;
  flex-wrap: wrap;
  margin-top: 22px;
  padding: 16px 22px;
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-xl);
  box-shadow: var(--shadow-sm);

  &__actions {
    display: flex;
    align-items: center;
    gap: 12px;
    flex-wrap: wrap;
    margin-left: auto;
  }
}

/* ============================================================
   顶栏导航：工具入口
   改版前「我的词库」是侧栏里的一个加号、「历史记录」藏在
   右下角玻璃圆钮里——两个真实存在的能力，用户却几乎找不到。
   这里把它们提到顶栏，成为与现实网站一致的固定导航位。
   ============================================================ */
.app-nav {
  display: flex;
  align-items: center;
  gap: 4px;
}

/* 导航项：胶囊悬停底。
   原来是「透明 + 底部 2px 下划线」，鼠标移上去只换一条细线，
   在一块白卡里几乎察觉不到。悬停改成浅灰圆角底，
   手指/鼠标扫过时每一格都有明确的响应区。 */
.app-nav__item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: 38px;
  padding: 0 14px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 600;
  color: var(--c-text-sub);
  background-color: transparent;
  border: 0;
  border-radius: var(--radius-pill);
  cursor: pointer;
  white-space: nowrap;
  transition: color var(--dur) var(--ease), background-color var(--dur) var(--ease);
}

.app-nav__item:hover {
  color: var(--c-text);
  background-color: var(--c-surface-sunken);
}

.app-nav__item[aria-pressed='true'] {
  color: var(--c-primary-dark);
  background-color: var(--c-primary-soft);
}

/* 紧急卡入口：全页唯一的实心红。
   它对应「突发情况」，必须是导航里最扎眼的一颗；
   白字配 #b42318 对比度约 7.1:1，达到 AAA。 */
.app-nav__item--sos {
  color: #ffffff;
  background-color: #b42318;
}

.app-nav__item--sos:hover {
  color: #ffffff;
  background-color: #8f1c13;
}

/* 顶栏录音快捷入口：全页唯一一处实心蓝。
   它是最高频、最紧急的操作，值得用最重的一颗按钮；
   其余入口都退成描边或浅底，层级一眼可辨。 */
.quick-record {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  min-height: 38px;
  padding: 0 16px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 700;
  color: #ffffff;
  background-color: var(--c-primary-btn);
  border: 1px solid var(--c-primary-dark);
  border-radius: var(--radius-pill);
  box-shadow: var(--shadow-xs);
  cursor: pointer;
  white-space: nowrap;
  transition: background-color var(--dur) var(--ease), transform var(--dur) var(--ease),
    box-shadow var(--dur) var(--ease);

  svg {
    width: 17px;
    height: 17px;
    fill: currentColor;
  }

  &:hover:not(:disabled) {
    background-color: var(--c-primary-dark);
    transform: translateY(-1px);
    box-shadow: var(--shadow-sm);
  }

  &:active:not(:disabled) {
    transform: translateY(1px);
    box-shadow: none;
  }

  &:disabled {
    color: var(--c-text-sub);
    background-color: var(--c-surface-sunken);
    border-color: var(--c-border);
    box-shadow: none;
    cursor: not-allowed;

    svg { opacity: 0.5; }
  }
}

/* 录音进行中：按钮转成功能红（全站红色只用于「正在录音」这一件事），
   内部波形持续起伏。这是整个界面最重要的状态信号——
   用户可能在诊室里、背对着屏幕，回身扫一眼就要知道「还在录」。 */
.quick-record--live {
  background-color: var(--c-danger-mark);
  border-color: var(--c-danger-dark);
  animation: recordPulse 2.4s var(--ease) infinite;
}

.quick-record--live:hover:not(:disabled) {
  background-color: var(--c-danger-dark);
}

@keyframes recordPulse {
  0%, 100% { box-shadow: 0 0 0 0 rgba(255, 77, 79, 0.35); }
  55% { box-shadow: 0 0 0 7px rgba(255, 77, 79, 0); }
}

/* 识别处理中：保持蓝色但降低饱和，避免与"正在录音"混淆 */
.quick-record--busy {
  background-color: var(--c-primary-dark);
  border-color: var(--c-primary-dark);
  cursor: progress;
}

.app-nav__badge {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 20px;
  height: 20px;
  padding: 0 6px;
  font-family: var(--font-num);
  font-size: var(--fs-tiny);
  font-weight: 600;
  color: var(--c-primary-dark);
  background-color: var(--c-primary-soft);
  border-radius: var(--radius-pill);
}

/* 大字模式按钮内的线性图标（进入=四角展开，退出=四角收拢） */
.app-nav__focus-icon {
  width: 17px;
  height: 17px;
  flex: none;
}

/* 大字模式激活态：按钮变为醒目的实心「返回标准版」，
   保证用户在放大视图里一眼找得到退出入口，不依赖图标猜含义。 */
.app-nav__item--focus-on,
.app-nav__item--focus-on:hover {
  color: #ffffff;
  background-color: var(--c-primary-btn, #2f6bff);
  box-shadow: var(--shadow-sm);
}

.app-nav__item--focus-on:active:not(:disabled) {
  background-color: var(--c-primary-dark, #1f4fd6);
}

/* ---------- 首屏加载态 ---------- */
.app-loading {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 16px;
  padding: 80px 24px;
  font-size: var(--fs-large);
  color: var(--c-text-sub);

  .soundwave {
    color: var(--c-primary);
  }
}

/* ============================================================
   主工作台：不对称双栏 + 中缝竖线
   左栏 1.35fr（对方说 + 录音）比右栏 1fr（我说给对方听）更宽，
   形成视觉主次——「听对方说」是这个工具的主任务。
   ============================================================ */
.work {
  display: grid;
  grid-template-columns: 1.35fr 1fr;
  gap: 0;
  /* 从 start 改为 stretch —— 这是「底部多出一截」的根因修复。
     start 会让两栏各自按内容撑高，右栏内容多就比左栏长出一段，
     页面底部因此出现一侧突出、一侧凹陷的错位。
     stretch 让两栏等高，再由各自的末块吸收剩余空间，底部自然齐平。 */
  align-items: stretch;
}

.work__core,
.work__side {
  display: flex;
  flex-direction: column;
  /* 字号上调后面板本身变高，间距从 30 收到 22：
     既保持分块清晰，又让一屏能装下更多内容。 */
  gap: 22px;
  min-width: 0;
}

/* 两栏的最后一个面板吸收剩余高度。
   内容较多的那一栏没有剩余空间，flex-grow 不生效、保持自然高度；
   较矮的那一栏由末块补齐，于是两栏底边始终齐平。
   这是比「固定高度」更稳的做法：内容增减时不需要重新调数值。 */
.work__core > .panel:last-child,
.work__side > .panel:last-child {
  flex: 1 1 auto;
}

/* 被补齐出来的多余空间，让面板正文在「标题以下」的区域垂直居中。
   为什么要居中而不是留到底部：
     留到底部会像「内容缺了一块」，居中则读作「这块本来就留了呼吸区」。
     内容足够长时没有多余空间，margin-auto 不产生任何效果，
     所以不需要针对内容量写判断。 */
.work__core > .panel:last-child > :last-child:not(.panel-title) {
  margin-top: auto;
  margin-bottom: auto;
}

/* 会话产物面板里是「页签 + 两个 tabpanel」，
   真正的正文在 [role="tabpanel"] 里，而不是面板的最后一个子元素
   （最后一个是隐藏的「核对清单」，把居中加在它身上等于没加）。
   两个 tabpanel 同时给 auto，可见的那个自动居中，隐藏的不占位。 */
.work__side > .panel--output > [role="tabpanel"] {
  margin-top: auto;
  margin-bottom: auto;
}

/* 中缝：一条贯穿的竖规则线，像报纸的栏间线，把「听」与「说」分开 */
.work__side {
  padding-left: 24px;
  /* 原来的 1px 竖线在两栏都变白后反而成了视觉噪声，
     改用间距 + 两栏各自的底色层级来分。 */
  border-left: 0;
}

/* 右栏吸顶：桌面双栏时侧轨固定在视口顶部，左栏长内容滚动时右栏输入区始终可见。
   侧轨自身比视口高时在内部滚动（max-height + overflow-y:auto），不会截断内容。 */
@media (min-width: 1024px) {
  .work__side--sticky {
    position: sticky;
    top: 16px;
    align-self: start;
    max-height: calc(100vh - 32px);
    overflow-y: auto;
    overscroll-behavior: contain;
    scrollbar-width: thin;
    /* 右侧留出 4px 给滚动条/投影，避免阴影被裁掉 */
    margin-right: -4px;
    padding-right: 4px;
  }
}

/* 手机端底部常驻操作条：默认隐藏，窄屏显示；安全区留白避免被手势条盖住 */
.mobar {
  display: none;
}

@media (max-width: 767px) {
  .mobar {
    position: fixed;
    left: 0;
    right: 0;
    bottom: 0;
    z-index: 40;
    display: flex;
    gap: 10px;
    padding: 10px 16px calc(10px + env(safe-area-inset-bottom));
    background-color: rgba(255, 255, 255, 0.96);
    border-top: 1px solid var(--c-border);
    box-shadow: 0 -4px 16px rgba(15, 23, 42, 0.08);
    backdrop-filter: blur(8px);
  }

  .mobar__btn {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    gap: 6px;
    flex: 1;
    min-height: 48px;
    font-size: var(--fs-body);
    font-weight: 700;
    color: var(--c-text);
    background-color: var(--c-surface);
    border: 1px solid var(--c-border-strong);
    border-radius: var(--radius-md, 10px);
    cursor: pointer;

    svg {
      width: 20px;
      height: 20px;
      fill: currentColor;
    }

    &:disabled {
      opacity: 0.5;
      cursor: not-allowed;
    }
  }

  .mobar__btn--main {
    flex: 1.5;
    color: #ffffff;
    background-color: var(--c-primary-btn);
    border-color: transparent;

    svg {
      fill: none;
      stroke: currentColor;
      stroke-width: 1.8;
    }
  }

  /* SOS 固定在拇指热区：基线审计发现「紧急卡」原在横滑导航最末端，
     360px 下右缘 R500，用户必须发现并滑动导航才能找到，紧急场景不可接受。 */
  .mobar__btn--sos {
    flex: 0 0 auto;
    padding: 0 14px;
    color: #ffffff;
    background-color: #b42318;
    border-color: transparent;

    svg {
      width: 21px;
      height: 21px;
      fill: none;
      stroke: currentColor;
    }

    &:active {
      background-color: #912018;
    }
  }
}

/* ============================================================
   面板：不再是「白卡片浮在灰底上」，而是纸面上的版面区块
   靠顶部细规则线与留白分区，不靠阴影与圆角
   ============================================================ */
/* 面板 = 卡片：白底 + 细边 + 轻投影。
   v4 是透明底 + 1px 发丝线，在暖白纸上几乎看不出边界，
   这是「各板块区分不开」的根因。v5 改为实体卡片，
   底色与投影一起把每块托起来。 */
.panel {
  position: relative;
  display: flex;
  flex-direction: column;
  padding: 24px 26px 26px;
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-xs);
}

/* 「我说给对方听」这一块用浅灰底，与「对方说」的白底拉开一档明度。
   两块并排时，一眼就能分出「听」和「说」。 */
.panel--talk {
  background-color: var(--c-surface-sunken);
  border-color: var(--c-border);
}

/* 录音操作区：比同栏的「对方说」再退半档，
   让「看内容」和「做操作」在层次上分开。 */
.panel--record {
  background-color: var(--c-surface-sunken);
}

/* 会话产物：白底，但用紫色标识区分 */
.panel--output {
  background-color: var(--c-surface);
}

/* 左栏面板之间的间距统一交给父级 gap 处理。
   旧规则在这里又加了 20px，与 gap 22 叠加成 42px——
   比右栏大近一倍，两栏节奏对不上，也白占首屏高度。 */
.work__core .panel + .panel {
  margin-top: 0;
}

/* ============================================================
   会话产物：沟通教练 / 核对清单 的标签切换
   两组内容同属「这次沟通之后要做什么」，因此共用一个面板，
   而不是把侧轨切成三个互不相干的方块。
   ============================================================ */
.out__tabs {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  /* 五个页签（含学习护航）在窄右栏允许换行，避免横向溢出 */
  flex-wrap: wrap;
  width: fit-content;
  max-width: 100%;
  padding: 3px;
  margin-bottom: 18px;
  background-color: var(--c-surface-sunken);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-lg);
}

@media (max-width: 1180px) {
  .out__tab {
    padding: 0 11px;
  }
}

.out__tab {
  min-height: 34px;
  padding: 0 16px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 600;
  color: var(--c-text-sub);
  background-color: transparent;
  border: 0;
  border-radius: var(--radius-pill);
  cursor: pointer;
  transition: color var(--dur) var(--ease), background-color var(--dur) var(--ease),
    box-shadow var(--dur) var(--ease), transform var(--dur-fast) var(--ease);
}

.out__tab:hover {
  color: var(--c-text);
  background-color: rgba(255, 255, 255, 0.72);
}

/* 按下时轻微收缩，再弹回：给「切换页签」一个手感 */
.out__tab:active {
  transform: scale(0.97);
}

.out__tab[aria-selected='true'] {
  color: var(--c-primary-dark);
  background-color: var(--c-surface);
  box-shadow: var(--shadow-xs);
}

/* 面板标题右侧的补充说明（如「3 轮」） */
.panel-title__meta {
  margin-left: auto;
  font-family: var(--font-num);
  font-size: var(--fs-tiny);
  font-weight: 400;
  letter-spacing: 0.06em;
  color: var(--c-text-sub);
}

/* 回放面板的会话选择器：放在标题行右端，
   沿用下划线式次级控件，不做成独立的醒目控件 */
.replay-pick {
  margin-left: 10px;
}

.replay-pick__select {
  max-width: 190px;
  min-height: 30px;
  padding: 0 6px;
  font-family: inherit;
  font-size: var(--fs-small);
  color: var(--c-text-sub);
  background-color: transparent;
  border: 0;
  border-bottom: 1px solid var(--c-border-strong);
  border-radius: 0;
  cursor: pointer;
  text-overflow: ellipsis;

  &:hover {
    color: var(--c-text);
    border-bottom-color: var(--c-text-sub);
  }
}

/* 「把转写整理成学习笔记」入口：与学习护航主色呼应的描边按钮 */
.replay-study-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  width: 100%;
  min-height: 44px;
  margin-top: 12px;
  padding: 10px 16px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 700;
  color: #0a7a55;
  background-color: rgba(14, 159, 110, 0.08);
  border: 1px solid rgba(14, 159, 110, 0.45);
  border-radius: var(--radius-md, 12px);
  cursor: pointer;
  transition: background-color 0.18s ease, border-color 0.18s ease, transform 0.12s ease;

  &:hover:not(:disabled) {
    background-color: rgba(14, 159, 110, 0.14);
    border-color: #0e9f6e;
  }

  &:active:not(:disabled) {
    transform: scale(0.99);
  }

  &:disabled {
    color: var(--c-text-disabled, #9aa4b2);
    background-color: var(--c-surface-sunken, #f3f5f7);
    border-color: var(--c-border, #e3e7ec);
    cursor: not-allowed;
  }

  &:focus-visible {
    outline: 3px solid rgba(14, 159, 110, 0.35);
    outline-offset: 2px;
  }
}

/* ============================================================
   大字模式
   在诊室、柜台、银行这类嘈杂环境里，用户需要的不是更多信息，
   而是「对方正在说的那一句话」足够大、能看清。
   因此这个模式收起全部次要信息，只留下三样：当前原话、录音控制、退出入口。
   ============================================================ */
.app--focus {
  gap: 20px;

  .app-nav,
  .work__side,
  .panel--replay,
  .app-footer {
    display: none;
  }

  /* 场景、语种、模型状态在这个模式下都是干扰：用户此刻只想看清那句话 */
  :deep(.ctx) {
    display: none;
  }

  .work {
    grid-template-columns: 1fr;
  }

  .work__core {
    gap: 26px;
  }

  /* 原话放到最大：这是整个模式存在的理由。
     上限取 72px 而不是 88px——再大就会把录音按钮挤出首屏，
     而录音按钮恰恰是这个模式里除阅读之外的另一个刚需。 */
  :deep(.hero__text) {
    font-size: clamp(40px, 5.2vw, 72px);
    line-height: 1.42;
  }

  :deep(.hero) {
    padding: 10px 0 10px 30px;
    border-left-width: 4px;
  }

  /* 要点提炼与纠错提示在这个模式下是干扰，先收起来 */
  :deep(.summary),
  :deep(.corr) {
    display: none;
  }

  /* 录音按钮同步放大，方便在嘈杂环境里盲按 */
  :deep(.btn--main) {
    min-height: 96px;
    font-size: var(--fs-h2);
  }
}

/* ---------- 历史记录抽屉：桌面右侧滑入 / 手机底部整屏滑入 ---------- */
.drawer {
  position: fixed;
  inset: 0;
  z-index: 950;
}

.drawer__mask {
  position: absolute;
  inset: 0;
  background-color: rgba(20, 24, 32, 0.38);
  backdrop-filter: blur(3px);
  animation: fadeIn 0.2s ease both;
}

.drawer__panel {
  position: absolute;
  top: 0;
  right: 0;
  bottom: 0;
  display: flex;
  flex-direction: column;
  width: min(460px, 92vw);
  padding: 26px 24px;
  background-color: var(--c-surface);
  border-left: 1px solid var(--c-border-strong);
  box-shadow: var(--shadow-lg);
  animation: drawerInRight 0.26s var(--ease-out) both;
}

.drawer__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding-bottom: 14px;
  margin-bottom: 16px;
  border-bottom: 1px solid var(--c-border);
}

.drawer__title {
  font-family: var(--font-display);
  font-size: var(--fs-h2);
  font-weight: 600;
  color: var(--c-text);
}

.drawer__close {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
  width: 40px;
  height: 40px;
  color: var(--c-text-sub);
  background-color: transparent;
  border: 1px solid var(--c-border-strong);
  border-radius: 50%;
  cursor: pointer;
  transition: color 0.15s ease, border-color 0.15s ease;

  svg {
    width: 18px;
    height: 18px;
    fill: none;
    stroke: currentColor;
    stroke-width: 2;
    stroke-linecap: round;
  }

  &:hover {
    color: var(--c-text);
    border-color: var(--c-text-sub);
  }
}

.drawer__body {
  flex: 1 1 auto;
  min-height: 0;
  overflow-y: auto;
  /* V4.6：抽屉滚到顶/底时不把滚动链传给背后的页面 */
  overscroll-behavior: contain;
  -webkit-overflow-scrolling: touch;
}

/* 抽屉内导航：与「会话产物」标签同一套语言——下划线 + 朱砂选中线，
   不再用胶囊按钮，避免整个界面到处都是圆角药丸 */
.drawer__tabs {
  display: flex;
  align-items: center;
  gap: 2px;
  margin-bottom: 18px;
  border-bottom: 1px solid var(--c-border);
}

.drawer__tab {
  min-height: 38px;
  padding: 0 12px;
  margin-bottom: -1px;
  font-family: var(--font-display);
  font-size: var(--fs-body);
  font-weight: 600;
  color: var(--c-text-sub);
  background-color: transparent;
  border: 0;
  border-bottom: 2px solid transparent;
  cursor: pointer;
  transition: color 0.15s ease, border-color 0.15s ease;
}

.drawer__tab:hover {
  color: var(--c-text);
}

.drawer__tab[aria-selected='true'] {
  color: var(--c-text);
  border-bottom-color: var(--c-primary);
}

/* 抽屉自带标题，隐藏列表内部的重复标题，避免"历史记录"出现两次 */
.drawer__body :deep(.panel-title) {
  display: none;
}

@keyframes drawerInRight {
  from { transform: translateX(28px); opacity: 0; }
  to { transform: none; opacity: 1; }
}

@keyframes drawerInBottom {
  from { transform: translateY(28px); opacity: 0; }
  to { transform: none; opacity: 1; }
}

@keyframes fadeIn {
  from { opacity: 0; }
  to { opacity: 1; }
}

.app-footer {
  margin-top: 4px;
  padding-top: 14px;
  font-size: var(--fs-small);
  color: var(--c-text-sub);
  text-align: center;
  border-top: 1px solid var(--hairline);
}

/* 提示横幅：发丝描边 + 低饱和浅底，取代粗边与高饱和底色 */
.consent-banner {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 14px 20px;
  font-size: var(--fs-body);
  font-weight: 600;
  color: var(--c-warn);
  background-color: var(--c-warn-soft);
  border: 1px solid rgba(138, 100, 20, 0.3);
  border-radius: var(--radius-sm);
}

.global-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 14px 20px;
  font-size: var(--fs-body);
  font-weight: 600;
  color: var(--c-danger-dark);
  background-color: var(--c-danger-soft);
  border: 1px solid rgba(168, 52, 42, 0.32);
  border-radius: var(--radius-sm);

  &__close {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 44px;
    height: 44px;
    padding: 0;
    color: var(--c-danger-dark);
    background: transparent;
    border: 1px solid rgba(154, 59, 48, 0.4);
    border-radius: var(--radius-sm);
    cursor: pointer;

    svg {
      width: 20px;
      height: 20px;
      fill: none;
      stroke: currentColor;
      stroke-width: 2.2;
      stroke-linecap: round;
    }
  }
}

/* ---------- 超宽屏（≥1800px）：放宽内容区，减少两侧空白 ----------
   实测 1920px 下内容区 1424px、两侧各留 248px，视觉重心偏左且浪费。
   放宽到 1680px 后内容区 1544px、两侧各 188px。
   正文可读性不受影响：摘要卡正文本身有 38ch 的行宽上限。 */
@media (min-width: 1800px) {
  .app {
    max-width: 1680px;
  }
}

/* ---------- 平板端（768–1023px）：保持双栏，收窄边距、加大触控目标 ---------- */
@media (max-width: 1023px) {
  .app {
    padding-left: 20px;
    padding-right: 20px;
  }

  .work,
  .work__core,
  .work__side {
    gap: 22px;
  }

  /* 平板双栏：实测 768px 下 1.35fr/1fr 会把右栏压到 296px，
     "我说给对方听"的输入区窄到难以阅读。改成 1.1fr/1fr 后右栏约 353px。 */
  .work {
    grid-template-columns: 1.1fr 1fr;
  }

  .work__side {
    padding-left: 22px;
  }
}

/* ---------- 手机端（<768px）：单列堆叠，顺序 对方说 → 开始录音 → 我说给对方听；
              中缝竖线改为横向分隔线，历史抽屉改为底部整屏滑出 ---------- */
@media (max-width: 767px) {
  .app {
    padding: 0 16px calc(78px + env(safe-area-inset-bottom));
    gap: 20px;
  }

  .app-header {
    margin-top: 16px;
    /* 顶栏改成白卡后必须给左右内边距，否则品牌标与按钮会贴着卡片边缘 */
    padding: 14px 16px;
    gap: 12px;
    border-radius: var(--radius-lg);
  }

  /* 品牌：手机上收小一号。
     42px 的中文名在 414px 宽里会折成两行，把顶栏撑到 200px 高；
     英文标识的字距是给宽屏用的，手机上直接省掉。 */
  :deep(.brandmark--lg) {
    gap: 10px;
  }

  :deep(.brandmark__kicker) {
    display: none;
  }

  :deep(.brandmark--lg .brandmark__title) {
    font-size: var(--fs-h3);
    line-height: 1.3;
  }

  :deep(.brandmark--lg .brandmark__mark) {
    width: 34px;
    height: 34px;
  }

  /* 副标题（"录音识别 · 大字要点 · 语音回话"）在手机上是纯装饰：
     它占掉一整行，把顶栏推到 190px。窄屏直接省掉。 */
  :deep(.brandmark__sub) {
    display: none;
  }

  /* 手机端工具导航：历史与紧急卡已由底部 mobar 常驻承载，此处不再重复；
     剩余「场景剧本 / 我的词库 / 求助短语」等分整行，全部一眼可见，
     不再使用隐藏滚动条的横滑（基线审计：横滑末端的紧急卡 R500 被裁，SOS 不可发现）。 */
  .app-nav {
    order: 3;
    width: 100%;
    margin-top: 2px;
    gap: 6px;
    overflow: visible;
  }

  .app-nav .app-nav__item--history,
  .app-nav .app-nav__item--sos {
    display: none;
  }

  .app-nav .app-nav__item {
    flex: 1 1 0;
    min-width: 0;
    min-height: 40px;
    padding: 0 6px;
    text-align: center;
    white-space: normal;
    line-height: 1.25;
  }

  /* 操作区独占一行但不再横滑：手机上录音由底部 mobar 常驻承载，
     顶栏的重复录音按钮隐藏，给显示模式 / 大字模式 / 账户留出完整一行，
     避免末端账户入口被裁切（基线审计：账户按钮 R398 > 360）。 */
  .app-header__actions {
    order: 2;
    width: 100%;
    margin-left: 0;
    gap: 8px;
    flex-wrap: nowrap;
    overflow: visible;
  }

  .app-header__actions .quick-record {
    display: none;
  }

  .app-header__actions > * {
    flex: none;
  }

  .app-header__actions .app-nav__item--focus {
    min-height: 40px;
    padding: 0 14px;
    font-size: var(--fs-small);
  }

  /* 输出区 Tab：手机端整行均分并允许换行（含「电话护航」共 4 个），触控高度 40px */
  .out__tabs {
    display: flex;
    width: 100%;
    flex-wrap: wrap;
    border-radius: var(--radius-lg);
  }

  .out__tab {
    flex: 1 1 auto;
    min-height: 40px;
    padding: 8px 12px;
  }

  /* 回放选择器（切换历史会话）原高仅 30px */
  .replay-pick__select {
    min-height: 40px;
    max-width: 172px;
  }

  /* 抽屉底部留出 iPhone 安全区 */
  .drawer__body {
    padding-bottom: calc(20px + env(safe-area-inset-bottom));
  }

  /* 账户只留头像，名字在窄屏是纯占位 */
  :deep(.account__name) {
    display: none;
  }

  :deep(.account__trigger) {
    flex: none;
    padding: 0 9px 0 5px;
  }

  .work {
    grid-template-columns: 1fr;
    gap: 26px;
  }

  .work__core,
  .work__side {
    gap: 26px;
  }

  /* 单列时中缝竖线没有意义，改为一段留白 + 细横线分隔「听」与「说」 */
  .work__side {
    padding-left: 0;
    padding-top: 26px;
    border-left: 0;
    border-top: 1px solid var(--c-border);
  }

  .panel {
    padding-top: 20px;
  }

  .drawer__panel {
    top: auto;
    left: 0;
    width: auto;
    max-height: 90vh;
    /* V4.6：支持动态视口高度的手机浏览器（地址栏伸缩时不被遮挡） */
    max-height: 92dvh;
    border-left: 0;
    border-top: 1px solid var(--c-border-strong);
    border-radius: var(--radius-lg) var(--radius-lg) 0 0;
    animation-name: drawerInBottom;
  }

  /* V4.6：手机端遮罩去掉毛玻璃后略加深，保证抽屉与背景的层次 */
  .drawer__mask {
    background-color: rgba(20, 24, 32, 0.46);
  }
}

/* ============================================================
   V4.4 专注工作台 + 一体化视觉
   1. 上下文条单一表面  2. 听/说/学任务切换  3. 双栏一体化表面
   4. 桌面专注与录音弱化 5. 手机五槽底栏 + SOS FAB 6. 工具箱菜单
   ============================================================ */

/* 整体节奏收紧：区块间距由 26 收到 20，配合卡片内分区留白 */
.app {
  gap: 20px;
}

/* ---------- 1. 一体化上下文条：会话状态 + 场景/语种 ---------- */
.context-strip {
  display: flex;
  flex-direction: column;
  min-width: 0;
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-xs);
}

.context-strip :deep(.conv) {
  margin: 0;
  padding: 13px 20px 12px;
  background: transparent;
  border: 0;
  border-radius: 0;
  box-shadow: none;
}

.context-strip :deep(.ctx) {
  padding: 10px 20px 13px;
  border-top: 1px solid var(--c-border);
  border-bottom: 0;
}

/* ---------- 2. 一级任务切换条 ---------- */
.task-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  min-width: 0;
}

.task-switch {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 4px;
  max-width: 100%;
  background-color: var(--c-surface-sunken);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-pill);
}

.task-switch__btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  min-height: 40px;
  padding: 0 18px;
  margin: 0;
  font-family: inherit;
  font-size: var(--fs-body);
  font-weight: 700;
  line-height: 1.2;
  color: var(--c-text-sub);
  background: transparent;
  border: 0;
  border-radius: var(--radius-pill);
  cursor: pointer;
  white-space: nowrap;
  -webkit-tap-highlight-color: transparent;
  transition: background-color 0.18s ease, color 0.18s ease, box-shadow 0.18s ease;
}

.task-switch__btn .task-switch__icon {
  width: 19px;
  height: 19px;
  flex: none;
}

.task-switch__btn.is-active {
  color: #ffffff;
  background-color: var(--c-primary-btn);
  box-shadow: 0 2px 8px rgba(22, 87, 224, 0.28);
}

.task-switch__btn:not(.is-active):hover {
  color: var(--c-text);
  background-color: rgba(255, 255, 255, 0.78);
}

.task-switch__btn:focus-visible,
.lane-focus-toggle:focus-visible {
  outline: 3px solid rgba(22, 87, 224, 0.35);
  outline-offset: 2px;
}

.task-switch__label--short {
  display: none;
}

/* 学习按钮同时挂着旧版 .out__tab 钩子类（回归脚本依赖），
   在这里复位其独立卡片外观，视觉完全交给 .task-switch__btn。 */
.task-switch__btn.out__tab,
.task-switch__btn.out__tab[aria-selected='true'] {
  min-height: 40px;
  padding: 0 18px;
  font-size: var(--fs-body);
  font-weight: 700;
  color: var(--c-text-sub);
  background: transparent;
  box-shadow: none;
}

.task-switch__btn.out__tab.is-active,
.task-switch__btn.out__tab[aria-selected='true'].is-active {
  color: #ffffff;
  background-color: var(--c-primary-btn);
  box-shadow: 0 2px 8px rgba(22, 87, 224, 0.28);
}

/* 桌面专属「专注当前栏」开关 */
.lane-focus-toggle {
  margin-left: auto;
  display: inline-flex;
  align-items: center;
  gap: 7px;
  min-height: 40px;
  padding: 0 16px;
  font-family: inherit;
  font-size: var(--fs-small);
  font-weight: 700;
  color: var(--c-text-sub);
  background-color: var(--c-surface);
  border: 1px solid var(--c-border-strong);
  border-radius: var(--radius-pill);
  cursor: pointer;
  white-space: nowrap;
  transition: background-color 0.18s ease, color 0.18s ease, border-color 0.18s ease;
}

.lane-focus-toggle svg {
  width: 17px;
  height: 17px;
  flex: none;
}

.lane-focus-toggle:hover {
  color: var(--c-text);
  border-color: var(--c-primary);
}

.lane-focus-toggle[aria-pressed='true'] {
  color: var(--c-primary-dark);
  background-color: var(--c-primary-soft);
  border-color: #b9cdfb;
}

/* ---------- 3. 双栏一体化表面：列即整张卡片，面板在卡内用发丝线分区 ---------- */
.work {
  gap: 18px;
}

.work__core,
.work__side {
  gap: 0;
  min-width: 0;
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-xs);
}

/* 中缝竖线与 padding 由「两张独立卡片 + gap」取代 */
.work__side {
  padding-left: 0;
  border-left: 1px solid var(--c-border);
}

.work__core > .panel,
.work__side > .panel {
  padding: 18px 22px;
  background: transparent;
  border: 0;
  border-radius: 0;
  box-shadow: none;
}

.work__core > .panel + .panel,
.work__side > .panel + .panel {
  border-top: 1px solid var(--c-border);
}

/* 去掉面板顶部彩色标识条：一体化后用标题层级与发丝分区即可，避免颜色碎片 */
.work .zone::before {
  display: none;
}

/* 学习护航独立工作区：StudyPanel 自身透明，由本区提供统一表面 */
.study-workspace {
  min-width: 0;
  padding: 20px 24px 22px;
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-xs);
}

/* ---------- 4. 任务互斥（≤1023）与桌面专注 / 录音弱化（≥1024） ---------- */
@media (max-width: 1023px) {
  /* 平板与手机：工作区降为单栏，由任务模式决定显示哪一栏 */
  .work {
    grid-template-columns: minmax(0, 1fr);
  }

  .work--task-listen .work__side,
  .work--task-speak .work__core {
    display: none;
  }

  /* 窄屏没有双栏，桌面专注开关无意义 */
  .lane-focus-toggle {
    display: none;
  }
}

/* 学习任务在所有视口都是完整独立工作区：隐藏听/说双栏 */
.work.work--task-study {
  display: none;
}

@media (min-width: 1024px) {
  /* 桌面专注：只保留当前任务对应的一栏并占满宽度 */
  .work--focus.work--task-listen,
  .work--focus.work--task-speak {
    grid-template-columns: minmax(0, 1fr);
  }

  .work--focus.work--task-listen .work__side,
  .work--focus.work--task-speak .work__core {
    display: none;
  }

  /* 录音中：无关栏轻微弱化（不禁用，仍可查看/点击），让注意力落在录音上 */
  .work--recording.work--task-listen .work__side,
  .work--recording.work--task-speak .work__core {
    opacity: 0.5;
    transition: opacity 0.3s ease;
  }
}

@media (prefers-reduced-motion: reduce) {
  .work--recording .work__side,
  .work--recording .work__core,
  .task-switch__btn,
  .lane-focus-toggle,
  .tools-menu__item {
    transition: none;
  }

  html {
    scroll-behavior: auto;
  }
}

/* ---------- 5. 工具箱菜单（抽屉内，全断点） ---------- */
.tools-menu {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.tools-menu__item {
  display: flex;
  align-items: center;
  gap: 13px;
  width: 100%;
  min-height: 52px;
  padding: 10px 14px;
  font-family: inherit;
  text-align: left;
  background-color: var(--c-surface);
  border: 1px solid var(--c-border);
  border-radius: 12px;
  cursor: pointer;
  -webkit-tap-highlight-color: transparent;
  transition: background-color 0.15s ease, border-color 0.15s ease, transform 0.1s ease;
}

.tools-menu__item:hover {
  background-color: var(--c-surface-sunken);
  border-color: var(--c-border-strong);
}

.tools-menu__item:active {
  transform: scale(0.996);
}

.tools-menu__item:focus-visible {
  outline: 3px solid rgba(22, 87, 224, 0.3);
  outline-offset: 2px;
}

.tools-menu__icon {
  flex: none;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 40px;
  height: 40px;
  border-radius: 11px;
  color: var(--c-primary-dark);
  background-color: var(--c-primary-soft);
}

.tools-menu__icon svg {
  width: 21px;
  height: 21px;
  fill: none;
  stroke: currentColor;
  stroke-width: 1.8;
  stroke-linecap: round;
  stroke-linejoin: round;
}

.tools-menu__text {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.tools-menu__text strong {
  font-size: var(--fs-body);
  font-weight: 700;
  color: var(--c-text);
}

.tools-menu__text small {
  font-size: var(--fs-small);
  line-height: 1.4;
  color: var(--c-text-sub);
}

.tools-menu__arrow {
  flex: none;
  font-size: 22px;
  line-height: 1;
  color: var(--c-text-sub);
}

.tools-menu__item--danger .tools-menu__icon {
  color: #ffffff;
  background-color: #b42318;
}

.tools-menu__item--danger .tools-menu__text strong {
  color: #b42318;
}

/* ============================================================
   手机端（≤767px）：顶部任务条让位给底部五槽栏
   ============================================================ */
@media (max-width: 767px) {
  .app {
    gap: 16px;
    /* 92px 让开五槽底栏（约 72px）；SOS FAB 顶边距底约 134px，
       追加到 146px 保证滚到底时页脚文字也能完整越过 FAB，不被压住 */
    padding-bottom: calc(146px + env(safe-area-inset-bottom));
  }

  /* 手机端一级切换由底部五槽栏承担，避免重复占高 */
  .task-bar {
    display: none;
  }

  /* 旧的顶部导航工具入口全部收进「工具」槽 */
  .app-nav {
    display: none;
  }

  .context-strip :deep(.conv) {
    padding: 12px 16px 10px;
  }

  .context-strip :deep(.ctx) {
    padding: 10px 16px 12px;
  }

  .context-strip :deep(.ctx__hint) {
    margin-top: 2px;
    font-size: 12px;
    line-height: 1.5;
  }

  .work {
    gap: 16px;
  }

  .work__core,
  .work__side {
    gap: 0;
  }

  /* 覆盖旧版手机中缝分隔：现在两栏各自是完整卡片，不再需要顶部发丝线 */
  .work__side {
    padding-top: 0;
    border-top: 1px solid var(--c-border);
  }

  .work__core > .panel,
  .work__side > .panel {
    padding: 16px 16px 18px;
  }

  .study-workspace {
    padding: 16px 14px 18px;
  }

  /* V4.6：抽屉四个页签（全部工具 / 场景剧本 / 我的词库 / 历史记录）
     固定单行四等份：360px 窄屏也不换行掉落，触控高度加到 44px。 */
  .drawer__tabs {
    display: grid;
    grid-template-columns: repeat(4, minmax(0, 1fr));
    gap: 0;
  }

  .drawer__tab {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 100%;
    min-height: 44px;
    padding: 0 4px;
    font-size: 14px;
    line-height: 1.2;
    text-align: center;
    white-space: nowrap;
  }

  /* ---------- 五槽任务栏：听 / 说 / 录音 / 学 / 工具 ---------- */
  .mobar.mobar--tasks {
    display: grid;
    grid-template-columns: repeat(5, minmax(0, 1fr));
    gap: 4px;
    padding: 8px 8px calc(8px + env(safe-area-inset-bottom));
  }

  .mobar__tab {
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 3px;
    min-height: 52px;
    padding: 6px 2px;
    font-family: inherit;
    font-size: 12px;
    font-weight: 700;
    line-height: 1.1;
    color: var(--c-text-sub);
    background: transparent;
    border: 0;
    border-radius: 12px;
    cursor: pointer;
    -webkit-tap-highlight-color: transparent;
    transition: background-color 0.15s ease, color 0.15s ease;
  }

  .mobar__tab svg {
    width: 22px;
    height: 22px;
    flex: none;
    fill: none;
    stroke: currentColor;
    stroke-width: 1.8;
    stroke-linecap: round;
    stroke-linejoin: round;
  }

  .mobar__tab.is-active {
    color: var(--c-primary-dark);
    background-color: var(--c-primary-soft);
  }

  .mobar__tab:focus-visible {
    outline: 3px solid rgba(22, 87, 224, 0.35);
    outline-offset: 1px;
  }

  /* 中央录音键：蓝色强调，纵向图标+文案，高度与两侧槽位齐平 */
  .mobar.mobar--tasks .mobar__record {
    flex: none;
    width: 100%;
    min-height: 56px;
    padding: 6px 2px;
    flex-direction: column;
    gap: 2px;
    font-size: 12px;
    border-radius: 14px;
  }

  .mobar__record svg {
    width: 22px;
    height: 22px;
  }

  .mobar__record-label {
    line-height: 1.1;
  }

  /* ---------- 紧急求助独立红色 FAB：悬浮于底栏右上方，任意任务可达 ---------- */
  .mobar__sos-fab.mobar__btn--sos {
    position: fixed;
    right: 14px;
    bottom: calc(82px + env(safe-area-inset-bottom));
    z-index: 45;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 52px;
    height: 52px;
    padding: 0;
    flex: none;
    color: #ffffff;
    background-color: #b42318;
    border: 0;
    border-radius: 50%;
    box-shadow: 0 8px 20px rgba(180, 35, 24, 0.42);
    cursor: pointer;
  }

  .mobar__sos-fab.mobar__btn--sos svg {
    width: 25px;
    height: 25px;
    fill: none;
    stroke: currentColor;
  }

  .mobar__sos-fab.mobar__btn--sos:active {
    background-color: #912018;
  }

  .mobar__sos-fab.mobar__btn--sos:focus-visible {
    outline: 3px solid rgba(180, 35, 24, 0.45);
    outline-offset: 2px;
  }
}

/* SOS FAB 仅手机端显示；桌面端紧急入口保留在顶部导航 */
.mobar__sos-fab {
  display: none;
}
</style>