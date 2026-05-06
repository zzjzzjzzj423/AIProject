const TOKEN_KEY = "amp_token";
const USER_KEY = "amp_user";
const ACTIVE_MEETING_KEY = "amp_active_meeting_id";
const FILE_METADATA_ACK_TIMEOUT_MS = 12000;
const FILE_METADATA_ACK_MAX_ATTEMPTS = 3;
const FILE_METADATA_BACKOFF_BASE_MS = 1000;
const FILE_METADATA_BACKOFF_JITTER_MS = 300;

const store = Vue.reactive({
    token: localStorage.getItem(TOKEN_KEY) || "",
    currentUser: loadJson(USER_KEY),
    activeMeetingId: loadActiveMeetingId(),
    meetingOptions: [],
    toast: {
        visible: false,
        text: "",
        type: "info"
    },
    toastTimer: null
});

function loadActiveMeetingId() {
    const raw = localStorage.getItem(ACTIVE_MEETING_KEY);
    if (!raw) {
        return null;
    }
    const value = Number(raw);
    return Number.isFinite(value) && value > 0 ? value : null;
}

function loadJson(key) {
    const text = localStorage.getItem(key);
    if (!text) {
        return null;
    }
    try {
        return JSON.parse(text);
    } catch {
        return null;
    }
}

function saveAuth(auth) {
    store.token = auth.token;
    store.currentUser = {
        userId: auth.userId,
        username: auth.username,
        realName: auth.realName,
        role: auth.role,
        status: "ENABLED"
    };
    localStorage.setItem(TOKEN_KEY, auth.token);
    localStorage.setItem(USER_KEY, JSON.stringify(store.currentUser));
}

function clearAuth() {
    store.token = "";
    store.currentUser = null;
    localStorage.removeItem(TOKEN_KEY);
    localStorage.removeItem(USER_KEY);
}

function setActiveMeeting(meetingId) {
    const id = Number(meetingId);
    if (!Number.isFinite(id) || id <= 0) {
        store.activeMeetingId = null;
        localStorage.removeItem(ACTIVE_MEETING_KEY);
        return;
    }
    store.activeMeetingId = id;
    localStorage.setItem(ACTIVE_MEETING_KEY, String(id));
}

function showToast(text, type = "info") {
    clearTimeout(store.toastTimer);
    store.toast.text = text;
    store.toast.type = type;
    store.toast.visible = true;
    store.toastTimer = setTimeout(() => {
        store.toast.visible = false;
    }, 3200);
}

function buildErrorMessage(error) {
    if (!error) {
        return "请求失败";
    }
    if (error.code) {
        return `[${error.code}] ${error.message || "请求失败"}`;
    }
    return error.message || "请求失败";
}

function handleRequestError(error) {
    showToast(buildErrorMessage(error), "error");
}

async function apiRequest(url, options = {}) {
    const { method = "GET", body, isFormData = false, timeoutMs = null } = options;
    const headers = Object.assign({}, options.headers || {});

    if (store.token) {
        headers.Authorization = `Bearer ${store.token}`;
    }
    if (!isFormData && body !== undefined) {
        headers["Content-Type"] = "application/json";
    }

    const useTimeout = Number.isFinite(timeoutMs) && timeoutMs > 0 && typeof AbortController !== "undefined";
    const controller = useTimeout ? new AbortController() : null;
    const timeoutId = useTimeout
        ? setTimeout(() => controller.abort(), timeoutMs)
        : null;
    let response;
    try {
        response = await fetch(url, {
            method,
            headers,
            body: body === undefined ? undefined : (isFormData ? body : JSON.stringify(body)),
            signal: controller ? controller.signal : undefined
        });
    } catch (cause) {
        if (timeoutId) {
            clearTimeout(timeoutId);
        }
        if (cause && cause.name === "AbortError") {
            const timeoutError = new Error(`请求超时：${timeoutMs}ms`);
            timeoutError.status = 0;
            timeoutError.code = "REQUEST_TIMEOUT";
            timeoutError.retryable = true;
            throw timeoutError;
        }
        const networkError = new Error((cause && cause.message) || "网络请求失败");
        networkError.status = 0;
        networkError.code = "NETWORK_ERROR";
        networkError.retryable = true;
        throw networkError;
    } finally {
        if (timeoutId) {
            clearTimeout(timeoutId);
        }
    }

    const text = await response.text();
    const data = parseResponseText(text);

    if (!response.ok) {
        const error = new Error((data && data.message) || text || `HTTP ${response.status}`);
        error.status = response.status;
        error.code = data && data.errorCode;
        const responseRetryable = data && data.retryable;
        error.retryable = typeof responseRetryable === "boolean"
            ? responseRetryable
            : response.status === 408 || response.status === 429 || response.status >= 500;

        if (response.status === 401) {
            clearAuth();
            window.location.hash = "#/login";
        }
        throw error;
    }

    return data;
}

function parseResponseText(text) {
    if (!text) {
        return {};
    }
    try {
        return JSON.parse(text);
    } catch {
        return { raw: text };
    }
}

async function ensureMeetingOptions(force = false) {
    if (!store.token) {
        store.meetingOptions = [];
        return [];
    }
    if (!force && store.meetingOptions.length) {
        return store.meetingOptions;
    }
    try {
        const page = await apiRequest("/api/v1/meetings?page=1&size=100");
        const records = page.records || [];
        store.meetingOptions = records;

        if (!store.activeMeetingId && records.length) {
            setActiveMeeting(records[0].id);
        }

        return records;
    } catch (error) {
        handleRequestError(error);
        return [];
    }
}

function formatTime(dateText) {
    if (!dateText) {
        return "-";
    }
    const date = new Date(dateText);
    if (Number.isNaN(date.getTime())) {
        return dateText;
    }
    return date.toLocaleString("zh-CN", { hour12: false });
}

function statusClass(status) {
    if (!status) {
        return "";
    }
    const value = String(status).toUpperCase();
    if (value.includes("FAILED") || value.includes("ERROR") || value.includes("TIMEOUT")) {
        return "fail";
    }
    if (value.includes("NOT_SYNCED") || value.includes("RUNNING") || value.includes("PROCESSING") || value.includes("RETRY") || value.includes("PENDING") || value.includes("DRAFT")) {
        return "warn";
    }
    if (value.includes("SUCCESS") || value.includes("COMPLETED") || value.includes("SYNCED") || value.includes("UPLOADED")) {
        return "success";
    }
    return "";
}

function isSuccessStatus(status) {
    if (!status) {
        return false;
    }
    const value = String(status).toUpperCase();
    return (value.includes("SUCCESS") || value.includes("COMPLETED") || value.includes("SYNCED")) && !value.includes("NOT_SYNCED");
}

function toTimecode(ms) {
    if (ms === null || ms === undefined || Number.isNaN(Number(ms))) {
        return "--:--:--";
    }
    const totalSeconds = Math.floor(Number(ms) / 1000);
    const hours = String(Math.floor(totalSeconds / 3600)).padStart(2, "0");
    const minutes = String(Math.floor((totalSeconds % 3600) / 60)).padStart(2, "0");
    const seconds = String(totalSeconds % 60).padStart(2, "0");
    return `${hours}:${minutes}:${seconds}`;
}

function prettyJson(value) {
    if (!value) {
        return "[]";
    }
    if (typeof value === "object") {
        return JSON.stringify(value, null, 2);
    }
    try {
        return JSON.stringify(JSON.parse(value), null, 2);
    } catch {
        return String(value);
    }
}

function normalizeDatetimeLocal(value) {
    if (!value) {
        return value;
    }
    return value.length === 16 ? `${value}:00` : value;
}

function fileTypeLabel(fileType) {
    const labels = {
        ORIGINAL_AUDIO: "原始音频",
        ORIGINAL_VIDEO: "原始视频",
        EXTRACTED_AUDIO: "提取音频"
    };
    if (!fileType) {
        return "自动识别";
    }
    return labels[String(fileType).toUpperCase()] || fileType;
}

function displayRole(role) {
    const labels = {
        SALES: "销售",
        MANAGER: "经理",
        ADMIN: "管理员"
    };
    if (!role) {
        return "未知角色";
    }
    return labels[String(role).toUpperCase()] || role;
}

function displaySourceType(sourceType) {
    const labels = {
        AUDIO: "音频",
        VIDEO: "视频"
    };
    if (!sourceType) {
        return "-";
    }
    return labels[String(sourceType).toUpperCase()] || sourceType;
}

function displayStatus(status) {
    if (!status) {
        return "-";
    }
    const labels = {
        ENABLED: "已启用",
        DISABLED: "已停用",
        DRAFT: "草稿",
        CREATED: "已创建",
        PENDING: "等待中",
        QUEUED: "已入队",
        RUNNING: "运行中",
        PROCESSING: "处理中",
        RETRY: "等待重试",
        RETRYING: "重试中",
        SUCCESS: "成功",
        COMPLETED: "已完成",
        FAILED: "失败",
        ERROR: "错误",
        TIMEOUT: "超时",
        UPLOADED: "已上传",
        UPLOAD_SUCCESS: "上传成功",
        UPLOAD_FAILED: "上传失败",
        ANALYSIS_SUCCESS: "分析成功",
        ANALYSIS_COMPLETED: "分析完成",
        ANALYSIS_FAILED: "分析失败",
        CRM_SYNCED: "CRM 已同步",
        CRM_NOT_SYNCED: "CRM 未同步",
        NOT_SYNCED: "未同步",
        SYNCED: "已同步"
    };
    const value = String(status).toUpperCase();
    if (labels[value]) {
        return labels[value];
    }
    const words = {
        ASR: "语音识别",
        TRANSCRIBE: "转写",
        LLM: "大模型",
        ANALYSIS: "分析",
        CRM: "CRM",
        SYNC: "同步",
        SUCCESS: "成功",
        COMPLETED: "完成",
        FAILED: "失败",
        ERROR: "错误",
        TIMEOUT: "超时",
        PENDING: "等待",
        RUNNING: "运行中",
        PROCESSING: "处理中",
        RETRY: "重试",
        NOT: "未"
    };
    return value.split("_").map((part) => words[part] || part).join(" ");
}

function displayJobType(jobType) {
    const labels = {
        ASR_TRANSCRIBE: "语音转写",
        LLM_ANALYSIS: "智能分析",
        CRM_SYNC: "CRM 同步",
        FILE_EXTRACT_AUDIO: "音频提取",
        VIDEO_EXTRACT_AUDIO: "视频提取音频"
    };
    if (!jobType) {
        return "任务";
    }
    const value = String(jobType).toUpperCase();
    return labels[value] || displayStatus(value);
}

function displayIntentionLevel(level) {
    const labels = {
        HIGH: "高",
        MEDIUM: "中",
        LOW: "低",
        UNKNOWN: "未知"
    };
    if (!level) {
        return "-";
    }
    return labels[String(level).toUpperCase()] || level;
}

function inferFileTypeFromMime(fileType, mimeType) {
    if (fileType) {
        return fileType;
    }
    if (mimeType && mimeType.startsWith("video/")) {
        return "ORIGINAL_VIDEO";
    }
    return "ORIGINAL_AUDIO";
}

async function computeFileSha256(file) {
    if (!file) {
        throw new Error("未选择文件");
    }
    if (!window.crypto || !window.crypto.subtle) {
        throw new Error("当前浏览器不支持 SHA-256");
    }
    const buffer = await file.arrayBuffer();
    const digest = await window.crypto.subtle.digest("SHA-256", buffer);
    const bytes = new Uint8Array(digest);
    return Array.from(bytes).map((b) => b.toString(16).padStart(2, "0")).join("");
}

function sleep(ms) {
    return new Promise((resolve) => setTimeout(resolve, ms));
}

function calculateBackoffDelayMs(retryIndex) {
    const jitterMs = Math.floor(Math.random() * FILE_METADATA_BACKOFF_JITTER_MS);
    return FILE_METADATA_BACKOFF_BASE_MS * Math.pow(2, retryIndex - 1) + jitterMs;
}

function isRetriableFileMetadataError(error) {
    if (!error) {
        return false;
    }
    if (error.code === "REQUEST_TIMEOUT"
        || error.code === "NETWORK_ERROR"
        || error.code === "FILE_COMMIT_ACK_INVALID") {
        return true;
    }
    return error.retryable === true;
}

function ensureFileCommitAck(response) {
    if (response && Number(response.id) > 0) {
        return response;
    }
    const error = new Error("文件元数据确认失败：缺少 fileId");
    error.code = "FILE_COMMIT_ACK_INVALID";
    error.retryable = true;
    throw error;
}

async function commitFileMetadataWithRetry(meetingId, payload) {
    let lastError = null;
    for (let attempt = 1; attempt <= FILE_METADATA_ACK_MAX_ATTEMPTS; attempt++) {
        try {
            const response = await apiRequest(`/api/v1/meetings/${meetingId}/files`, {
                method: "POST",
                body: payload,
                timeoutMs: FILE_METADATA_ACK_TIMEOUT_MS
            });
            return ensureFileCommitAck(response);
        } catch (error) {
            lastError = error;
            const shouldRetry = attempt < FILE_METADATA_ACK_MAX_ATTEMPTS
                && isRetriableFileMetadataError(error);
            if (!shouldRetry) {
                throw error;
            }
            await sleep(calculateBackoffDelayMs(attempt));
        }
    }
    throw lastError || new Error("文件元数据提交失败");
}

const AuthPage = {
    setup() {
        const router = VueRouter.useRouter();
        const mode = Vue.ref("login");
        const loading = Vue.ref(false);

        const loginForm = Vue.reactive({
            username: "",
            password: ""
        });

        const registerForm = Vue.reactive({
            username: "",
            password: "",
            realName: "",
            role: "SALES"
        });

        async function login() {
            if (loading.value) {
                return;
            }
            loading.value = true;
            try {
                const auth = await apiRequest("/api/v1/auth/login", {
                    method: "POST",
                    body: {
                        username: loginForm.username.trim(),
                        password: loginForm.password
                    }
                });
                saveAuth(auth);
                await ensureMeetingOptions(true);
                showToast("登录成功", "success");
                await router.replace("/meetings");
            } catch (error) {
                handleRequestError(error);
            } finally {
                loading.value = false;
            }
        }

        async function register() {
            if (loading.value) {
                return;
            }
            loading.value = true;
            try {
                const auth = await apiRequest("/api/v1/auth/register", {
                    method: "POST",
                    body: {
                        username: registerForm.username.trim(),
                        password: registerForm.password,
                        realName: registerForm.realName.trim(),
                        role: registerForm.role
                    }
                });
                saveAuth(auth);
                await ensureMeetingOptions(true);
                showToast("注册成功", "success");
                await router.replace("/meetings");
            } catch (error) {
                handleRequestError(error);
            } finally {
                loading.value = false;
            }
        }

        return {
            mode,
            loading,
            loginForm,
            registerForm,
            login,
            register
        };
    },
    template: `
        <div class="auth-shell">
            <div class="auth-card">
                <p class="eyebrow">AI 会议平台</p>
                <h1>登录系统</h1>
                <p class="subtitle">管理会议、上传音视频文件、运行 AI 处理流水线，并同步 CRM 记录。</p>

                <div class="auth-tabs">
                    <button class="tab-btn" :class="{ active: mode === 'login' }" @click="mode = 'login'" type="button">登录</button>
                    <button class="tab-btn" :class="{ active: mode === 'register' }" @click="mode = 'register'" type="button">注册</button>
                </div>

                <form v-if="mode === 'login'" class="form-grid" @submit.prevent="login">
                    <label class="field">
                        <span>用户名</span>
                        <input v-model.trim="loginForm.username" type="text" maxlength="32" required>
                    </label>
                    <label class="field">
                        <span>密码</span>
                        <input v-model="loginForm.password" type="password" maxlength="64" required>
                    </label>
                    <button class="btn" type="submit" :disabled="loading">{{ loading ? '提交中...' : '登录' }}</button>
                </form>

                <form v-if="mode === 'register'" class="form-grid" @submit.prevent="register">
                    <label class="field">
                        <span>用户名</span>
                        <input v-model.trim="registerForm.username" type="text" minlength="4" maxlength="32" required>
                    </label>
                    <label class="field">
                        <span>密码</span>
                        <input v-model="registerForm.password" type="password" minlength="6" maxlength="64" required>
                    </label>
                    <label class="field">
                        <span>真实姓名</span>
                        <input v-model.trim="registerForm.realName" type="text" maxlength="64" required>
                    </label>
                    <label class="field">
                        <span>角色</span>
                        <select v-model="registerForm.role" required>
                            <option value="SALES">销售</option>
                            <option value="MANAGER">经理</option>
                            <option value="ADMIN">管理员</option>
                        </select>
                    </label>
                    <button class="btn" type="submit" :disabled="loading">{{ loading ? '提交中...' : '注册' }}</button>
                </form>
            </div>
        </div>
    `
};

const AppLayout = {
    setup() {
        const router = VueRouter.useRouter();

        const userLabel = Vue.computed(() => {
            if (!store.currentUser) {
                return "未登录";
            }
            const name = store.currentUser.realName || store.currentUser.username;
            return `${name}（${displayRole(store.currentUser.role)}）`;
        });

        const activeMeetingLabel = Vue.computed(() => {
            if (!store.activeMeetingId) {
                return "暂无当前会议";
            }
            const meeting = store.meetingOptions.find((item) => Number(item.id) === Number(store.activeMeetingId));
            return meeting ? `${meeting.title} (#${meeting.id})` : `#${store.activeMeetingId}`;
        });

        async function logout() {
            clearAuth();
            setActiveMeeting(null);
            store.meetingOptions = [];
            showToast("已退出登录", "success");
            await router.replace("/login");
        }

        Vue.onMounted(() => {
            ensureMeetingOptions();
        });

        return {
            store,
            userLabel,
            activeMeetingLabel,
            logout
        };
    },
    template: `
        <div class="app-shell">
            <header class="topbar card">
                <div class="brand">
                    <span class="logo-dot"></span>
                    <div>
                        <p class="eyebrow">AI 会议平台</p>
                        <p class="brand-title">会议处理控制台</p>
                    </div>
                </div>

                <nav class="main-nav">
                    <router-link to="/meetings" class="nav-link">会议管理</router-link>
                    <router-link to="/uploads" class="nav-link">文件上传</router-link>
                    <router-link to="/tasks" class="nav-link">任务处理</router-link>
                </nav>

                <div class="topbar-meta">
                    <span class="chip">{{ userLabel }}</span>
                    <span class="chip chip-highlight">当前会议：{{ activeMeetingLabel }}</span>
                    <button class="btn btn-ghost btn-sm" type="button" @click="logout">退出登录</button>
                </div>
            </header>

            <main class="page-body">
                <router-view />
            </main>
        </div>
    `
};

const MeetingsPage = {
    setup() {
        const meetings = Vue.ref([]);
        const page = Vue.ref(1);
        const size = Vue.ref(10);
        const total = Vue.ref(0);
        const loading = Vue.ref(false);

        const selectedMeeting = Vue.ref(null);
        const detailLoading = Vue.ref(false);

        const showCreateModal = Vue.ref(false);
        const creating = Vue.ref(false);

        const createForm = Vue.reactive({
            title: "",
            customerName: "",
            salesUserId: "",
            createdBy: "",
            meetingTime: "",
            sourceType: "AUDIO"
        });

        const maxPage = Vue.computed(() => Math.max(1, Math.ceil(total.value / size.value)));

        function prefillIds() {
            if (!store.currentUser || !store.currentUser.userId) {
                return;
            }
            const userId = String(store.currentUser.userId);
            if (!createForm.salesUserId) {
                createForm.salesUserId = userId;
            }
            if (!createForm.createdBy) {
                createForm.createdBy = userId;
            }
        }

        function toDateTimeLocalValue(date = new Date()) {
            const pad = (n) => String(n).padStart(2, "0");
            return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
        }

        function resetCreateForm() {
            createForm.title = "";
            createForm.customerName = "";
            createForm.meetingTime = toDateTimeLocalValue();
            createForm.sourceType = "AUDIO";
            createForm.salesUserId = "";
            createForm.createdBy = "";
            prefillIds();
        }

        async function loadMeetings(targetPage = page.value) {
            if (loading.value) {
                return;
            }
            loading.value = true;
            try {
                const data = await apiRequest(`/api/v1/meetings?page=${targetPage}&size=${size.value}`);
                page.value = targetPage;
                total.value = Number(data.total || 0);
                meetings.value = data.records || [];
            } catch (error) {
                handleRequestError(error);
            } finally {
                loading.value = false;
            }
        }

        async function loadSelectedMeeting() {
            if (!store.activeMeetingId) {
                selectedMeeting.value = null;
                return;
            }
            detailLoading.value = true;
            try {
                selectedMeeting.value = await apiRequest(`/api/v1/meetings/${store.activeMeetingId}`);
            } catch (error) {
                selectedMeeting.value = null;
                handleRequestError(error);
            } finally {
                detailLoading.value = false;
            }
        }

        function chooseMeeting(id) {
            setActiveMeeting(id);
            showToast(`已切换当前会议：#${id}`, "success");
            loadSelectedMeeting();
        }

        function openCreateModal() {
            resetCreateForm();
            showCreateModal.value = true;
        }

        function closeCreateModal() {
            showCreateModal.value = false;
        }

        async function submitCreate() {
            if (creating.value) {
                return;
            }
            creating.value = true;
            try {
                const created = await apiRequest("/api/v1/meetings", {
                    method: "POST",
                    body: {
                        title: createForm.title.trim(),
                        customerName: createForm.customerName.trim(),
                        salesUserId: Number(createForm.salesUserId),
                        createdBy: Number(createForm.createdBy),
                        meetingTime: normalizeDatetimeLocal(createForm.meetingTime),
                        sourceType: createForm.sourceType
                    }
                });
                showToast(`会议创建成功：${created.meetingNo}`, "success");
                closeCreateModal();
                await Promise.all([loadMeetings(1), ensureMeetingOptions(true)]);
                setActiveMeeting(created.id);
                await loadSelectedMeeting();
            } catch (error) {
                handleRequestError(error);
            } finally {
                creating.value = false;
            }
        }

        Vue.watch(
            () => store.currentUser && store.currentUser.userId,
            () => prefillIds()
        );

        Vue.watch(
            () => store.activeMeetingId,
            () => {
                loadSelectedMeeting();
            }
        );

        Vue.onMounted(async () => {
            prefillIds();
            await Promise.all([loadMeetings(1), ensureMeetingOptions(true)]);
            if (store.activeMeetingId) {
                await loadSelectedMeeting();
            }
        });

        return {
            store,
            meetings,
            page,
            total,
            loading,
            maxPage,
            selectedMeeting,
            detailLoading,
            showCreateModal,
            creating,
            createForm,
            loadMeetings,
            chooseMeeting,
            openCreateModal,
            closeCreateModal,
            submitCreate,
            formatTime,
            statusClass,
            displayStatus,
            displaySourceType
        };
    },
    template: `
        <section class="card section-stack">
            <div class="section-head">
                <div>
                    <h2>会议管理</h2>
                    <p class="sub-text">查看全部会议、切换当前会议，并创建新会议。</p>
                </div>
                <button class="btn" type="button" @click="openCreateModal">创建会议</button>
            </div>

            <div class="section-head compact">
                <p class="sub-text">第 {{ page }} / {{ maxPage }} 页，共 {{ total }} 条记录</p>
                <div class="form-actions">
                    <button class="btn btn-secondary" type="button" @click="loadMeetings(page)" :disabled="loading">刷新</button>
                    <button class="btn btn-ghost" type="button" @click="loadMeetings(page - 1)" :disabled="loading || page <= 1">上一页</button>
                    <button class="btn btn-ghost" type="button" @click="loadMeetings(page + 1)" :disabled="loading || page >= maxPage">下一页</button>
                </div>
            </div>

            <div v-if="!meetings.length" class="empty-block">暂无会议记录。</div>
            <div v-if="meetings.length" class="list">
                <article class="list-item" v-for="meeting in meetings" :key="meeting.id">
                    <div class="list-item-head">
                        <p class="list-item-title">{{ meeting.title }} ({{ meeting.meetingNo }})</p>
                        <div class="form-actions">
                            <span class="tag" :class="statusClass(meeting.status)">{{ displayStatus(meeting.status) }}</span>
                            <button class="btn btn-ghost btn-sm" type="button" @click="chooseMeeting(meeting.id)">
                                {{ Number(store.activeMeetingId) === Number(meeting.id) ? '当前会议' : '设为当前' }}
                            </button>
                        </div>
                    </div>
                    <p class="list-item-meta">客户：{{ meeting.customerName }} | 来源：{{ displaySourceType(meeting.sourceType) }}</p>
                    <p class="list-item-meta">分析状态：{{ displayStatus(meeting.analysisStatus) }} | CRM：{{ displayStatus(meeting.crmSyncStatus) }}</p>
                    <p class="list-item-meta">会议时间：{{ formatTime(meeting.meetingTime) }} | 创建时间：{{ formatTime(meeting.createdAt) }}</p>
                </article>
            </div>

            <div class="card nested-card">
                <div class="section-head compact">
                    <h3>当前会议详情</h3>
                </div>
                <div v-if="detailLoading" class="empty-block">加载中...</div>
                <div v-if="!detailLoading && !selectedMeeting" class="empty-block">请先设置一个当前会议。</div>
                <div v-if="!detailLoading && selectedMeeting" class="detail-grid">
                    <p><strong>标题：</strong> {{ selectedMeeting.title }}</p>
                    <p><strong>会议编号：</strong> {{ selectedMeeting.meetingNo }}</p>
                    <p><strong>客户：</strong> {{ selectedMeeting.customerName }}</p>
                    <p><strong>来源：</strong> {{ displaySourceType(selectedMeeting.sourceType) }}</p>
                    <p><strong>销售用户 ID：</strong> {{ selectedMeeting.salesUserId }}</p>
                    <p><strong>创建人 ID：</strong> {{ selectedMeeting.createdBy }}</p>
                    <p><strong>状态：</strong> {{ displayStatus(selectedMeeting.status) }}</p>
                    <p><strong>会议时间：</strong> {{ formatTime(selectedMeeting.meetingTime) }}</p>
                </div>
            </div>

            <div v-if="showCreateModal" class="modal-mask" @click.self="closeCreateModal">
                <div class="modal-card">
                    <div class="section-head compact">
                        <h3>创建会议</h3>
                        <button class="btn btn-ghost btn-sm" type="button" @click="closeCreateModal">关闭</button>
                    </div>
                    <form class="form-grid two-col" @submit.prevent="submitCreate">
                        <label class="field">
                            <span>标题</span>
                            <input v-model.trim="createForm.title" type="text" maxlength="255" required>
                        </label>
                        <label class="field">
                            <span>客户名称</span>
                            <input v-model.trim="createForm.customerName" type="text" maxlength="255" required>
                        </label>
                        <label class="field">
                            <span>销售用户 ID</span>
                            <input v-model="createForm.salesUserId" type="number" min="1" required>
                        </label>
                        <label class="field">
                            <span>创建人 ID</span>
                            <input v-model="createForm.createdBy" type="number" min="1" required>
                        </label>
                        <label class="field">
                            <span>会议时间</span>
                            <input v-model="createForm.meetingTime" type="datetime-local" required>
                        </label>
                        <label class="field">
                            <span>来源类型</span>
                            <select v-model="createForm.sourceType" required>
                                <option value="AUDIO">音频</option>
                                <option value="VIDEO">视频</option>
                            </select>
                        </label>
                        <div class="modal-actions">
                            <button class="btn btn-secondary" type="button" @click="closeCreateModal">取消</button>
                            <button class="btn" type="submit" :disabled="creating">{{ creating ? '创建中...' : '创建会议' }}</button>
                        </div>
                    </form>
                </div>
            </div>
        </section>
    `
};

const UploadPage = {
    setup() {
        const meetingId = Vue.ref(store.activeMeetingId ? String(store.activeMeetingId) : "");
        const uploading = Vue.ref(false);
        const filesLoading = Vue.ref(false);
        const files = Vue.ref([]);

        const fileInputRef = Vue.ref(null);

        const uploadForm = Vue.reactive({
            file: null,
            fileType: "",
            uploadedBy: store.currentUser && store.currentUser.userId ? String(store.currentUser.userId) : "",
            durationSeconds: ""
        });

        function prefillUploader() {
            if (!uploadForm.uploadedBy && store.currentUser && store.currentUser.userId) {
                uploadForm.uploadedBy = String(store.currentUser.userId);
            }
        }

        async function loadFiles() {
            if (!meetingId.value) {
                files.value = [];
                return;
            }
            filesLoading.value = true;
            try {
                files.value = await apiRequest(`/api/v1/meetings/${meetingId.value}/files`);
            } catch (error) {
                files.value = [];
                handleRequestError(error);
            } finally {
                filesLoading.value = false;
            }
        }

        function onChooseFile(event) {
            const file = event.target.files && event.target.files[0] ? event.target.files[0] : null;
            uploadForm.file = file;
        }

        async function submitUpload() {
            if (!meetingId.value) {
                showToast("请先选择会议", "error");
                return;
            }
            if (!uploadForm.file) {
                showToast("请先选择文件", "error");
                return;
            }
            if (uploading.value) {
                return;
            }

            uploading.value = true;
            try {
                const file = uploadForm.file;
                const mimeType = file.type || "application/octet-stream";
                const resolvedFileType = inferFileTypeFromMime(uploadForm.fileType, mimeType);
                const fileHash = await computeFileSha256(file);

                const presigned = await apiRequest(`/api/v1/meetings/${meetingId.value}/files/presigned-upload`, {
                    method: "POST",
                    body: {
                        fileName: file.name,
                        mimeType,
                        fileHash
                    }
                });

                if (presigned.alreadyExists) {
                    showToast("文件已存在，已复用已有元数据", "success");
                    uploadForm.file = null;
                    uploadForm.fileType = "";
                    uploadForm.durationSeconds = "";
                    if (fileInputRef.value) {
                        fileInputRef.value.value = "";
                    }
                    await loadFiles();
                    return;
                }
                if (!presigned.objectKey) {
                    throw new Error("预签名上传响应缺少 objectKey");
                }

                const uploadHeaders = Object.assign({}, presigned.requiredHeaders || {});
                if (!uploadHeaders["Content-Type"] && !uploadHeaders["content-type"]) {
                    uploadHeaders["Content-Type"] = mimeType;
                }

                const uploadResponse = await fetch(presigned.uploadUrl, {
                    method: presigned.method || "PUT",
                    headers: uploadHeaders,
                    body: file
                });
                if (!uploadResponse.ok) {
                    const text = await uploadResponse.text();
                    throw new Error(text || `MinIO 上传失败（${uploadResponse.status}）`);
                }

                const metadataPayload = {
                    fileType: resolvedFileType,
                    fileName: file.name || "upload.bin",
                    objectKey: presigned.objectKey,
                    fileSize: file.size,
                    mimeType,
                    durationSeconds: uploadForm.durationSeconds ? Number(uploadForm.durationSeconds) : null,
                    fileHash,
                    uploadedBy: uploadForm.uploadedBy ? Number(uploadForm.uploadedBy) : null
                };
                const committed = await commitFileMetadataWithRetry(meetingId.value, metadataPayload);
                showToast(`文件提交成功（fileId=${committed.id}）`, "success");
                uploadForm.file = null;
                uploadForm.fileType = "";
                uploadForm.durationSeconds = "";
                if (fileInputRef.value) {
                    fileInputRef.value.value = "";
                }
                await loadFiles();
            } catch (error) {
                handleRequestError(error);
            } finally {
                uploading.value = false;
            }
        }

        async function downloadFile(file) {
            try {
                const payload = await apiRequest(`/api/v1/files/${file.id}/download-url`);
                const url = payload.downloadUrl;
                if (!url) {
                    throw new Error("缺少下载地址");
                }
                const link = document.createElement("a");
                link.href = url;
                link.target = "_blank";
                link.rel = "noopener";
                document.body.appendChild(link);
                link.click();
                link.remove();
                showToast("已开始下载", "success");
            } catch (error) {
                handleRequestError(error);
            }
        }

        Vue.watch(
            () => store.activeMeetingId,
            (id) => {
                meetingId.value = id ? String(id) : "";
            }
        );

        Vue.watch(
            () => store.currentUser && store.currentUser.userId,
            () => prefillUploader()
        );

        Vue.watch(
            meetingId,
            (id) => {
                if (!id) {
                    files.value = [];
                    setActiveMeeting(null);
                    return;
                }
                setActiveMeeting(Number(id));
                loadFiles();
            }
        );

        Vue.onMounted(async () => {
            prefillUploader();
            await ensureMeetingOptions(true);
            if (!meetingId.value && store.activeMeetingId) {
                meetingId.value = String(store.activeMeetingId);
            }
            if (!meetingId.value && store.meetingOptions.length) {
                meetingId.value = String(store.meetingOptions[0].id);
            }
            if (meetingId.value) {
                await loadFiles();
            }
        });

        return {
            store,
            meetingId,
            uploading,
            filesLoading,
            files,
            uploadForm,
            fileInputRef,
            onChooseFile,
            submitUpload,
            loadFiles,
            downloadFile,
            fileTypeLabel,
            formatTime,
            statusClass,
            displayStatus,
            displaySourceType
        };
    },
    template: `
        <section class="card section-stack">
            <div class="section-head">
                <div>
                    <h2>文件上传</h2>
                    <p class="sub-text">为选中的会议上传音频或视频文件。</p>
                </div>
            </div>

            <form class="form-grid two-col" @submit.prevent="submitUpload">
                <label class="field field-span">
                    <span>选择会议</span>
                    <select v-model="meetingId" required>
                        <option value="" disabled>请选择会议</option>
                        <option v-for="meeting in store.meetingOptions" :key="meeting.id" :value="String(meeting.id)">
                            {{ meeting.title }} (#{{ meeting.id }})
                        </option>
                    </select>
                </label>

                <label class="field field-span">
                    <span>选择文件</span>
                    <input ref="fileInputRef" type="file" @change="onChooseFile" required>
                </label>

                <label class="field">
                    <span>文件类型（可选）</span>
                    <select v-model="uploadForm.fileType">
                        <option value="">自动识别</option>
                        <option value="ORIGINAL_AUDIO">原始音频</option>
                        <option value="ORIGINAL_VIDEO">原始视频</option>
                        <option value="EXTRACTED_AUDIO">提取音频</option>
                    </select>
                </label>

                <label class="field">
                    <span>上传人 ID（可选）</span>
                    <input v-model="uploadForm.uploadedBy" type="number" min="1">
                </label>

                <label class="field">
                    <span>时长秒数（可选）</span>
                    <input v-model="uploadForm.durationSeconds" type="number" min="0">
                </label>

                <div class="upload-actions">
                    <button class="btn btn-secondary" type="button" @click="loadFiles" :disabled="filesLoading || !meetingId">刷新文件</button>
                    <button class="btn" type="submit" :disabled="uploading">{{ uploading ? '上传中...' : '上传文件' }}</button>
                </div>
            </form>

            <div class="section-head compact">
                <h3>已上传文件</h3>
            </div>

            <div v-if="filesLoading" class="empty-block">文件加载中...</div>
            <div v-if="!filesLoading && !meetingId" class="empty-block">请先选择会议。</div>
            <div v-if="!filesLoading && meetingId && !files.length" class="empty-block">暂无已上传文件。</div>
            <div v-if="!filesLoading && meetingId && files.length" class="list">
                <article class="list-item" v-for="file in files" :key="file.id">
                    <div class="list-item-head">
                        <p class="list-item-title">{{ file.fileName }}</p>
                        <div class="form-actions">
                            <span class="tag">{{ fileTypeLabel(file.fileType) }}</span>
                            <span class="tag" :class="statusClass(file.uploadStatus)">{{ displayStatus(file.uploadStatus) }}</span>
                        </div>
                    </div>
                    <p class="list-item-meta">大小：{{ file.fileSize || 0 }} 字节 | MIME：{{ file.mimeType || '-' }}</p>
                    <p class="list-item-meta">时长：{{ file.durationSeconds ?? '-' }} 秒 | 上传时间：{{ formatTime(file.createdAt) }}</p>
                    <div class="form-actions">
                        <button class="btn btn-ghost btn-sm" type="button" @click="downloadFile(file)">下载</button>
                    </div>
                </article>
            </div>
        </section>
    `
};

const TaskPage = {
    setup() {
        const meetingId = Vue.ref(store.activeMeetingId ? String(store.activeMeetingId) : "");

        const jobsLoading = Vue.ref(false);
        const jobs = Vue.ref([]);

        const dispatchLimit = Vue.ref(10);
        const dispatchResult = Vue.ref("");

        const crmLoading = Vue.ref(false);
        const crmRecords = Vue.ref([]);

        const detailModal = Vue.reactive({
            visible: false,
            loading: false,
            title: "任务详情",
            type: "job",
            error: "",
            payload: null
        });

        const crmLatest = Vue.computed(() => crmRecords.value.length ? crmRecords.value[0] : null);

        function canRetry(job) {
            const value = String(job.status || "").toUpperCase();
            return value.includes("FAILED") || value.includes("TIMEOUT");
        }

        function canView(job) {
            return isSuccessStatus(job.status);
        }

        async function loadJobs() {
            if (!meetingId.value) {
                jobs.value = [];
                return;
            }
            jobsLoading.value = true;
            try {
                jobs.value = await apiRequest(`/api/v1/meetings/${meetingId.value}/jobs`);
            } catch (error) {
                jobs.value = [];
                handleRequestError(error);
            } finally {
                jobsLoading.value = false;
            }
        }

        async function startPipeline() {
            if (!meetingId.value) {
                showToast("请先选择会议", "error");
                return;
            }
            try {
                const result = await apiRequest(`/api/v1/meetings/${meetingId.value}/pipeline/start`, {
                    method: "POST"
                });
                showToast(`流水线已启动，已创建 ${result.length || 0} 个任务`, "success");
                await loadJobs();
            } catch (error) {
                handleRequestError(error);
            }
        }

        async function dispatchOnce() {
            try {
                const result = await apiRequest(`/api/v1/jobs/dispatch-once?limit=${dispatchLimit.value}`, {
                    method: "POST"
                });
                dispatchResult.value = `请求=${result.requested}，领取=${result.picked}，成功=${result.succeeded}，失败=${result.failed}，跳过=${result.skipped}`;
                showToast("任务调度完成", "success");
                if (meetingId.value) {
                    await Promise.all([loadJobs(), loadCrmRecords()]);
                }
            } catch (error) {
                handleRequestError(error);
            }
        }

        async function retryJob(jobId) {
            try {
                await apiRequest(`/api/v1/jobs/${jobId}/retry`, {
                    method: "POST"
                });
                showToast(`任务 ${jobId} 已加入重试队列`, "success");
                await loadJobs();
            } catch (error) {
                handleRequestError(error);
            }
        }

        async function triggerCrmSync() {
            if (!meetingId.value) {
                showToast("请先选择会议", "error");
                return;
            }
            try {
                await apiRequest(`/api/v1/meetings/${meetingId.value}/crm-sync/trigger`, {
                    method: "POST"
                });
                showToast("CRM 同步任务已入队", "success");
                await Promise.all([loadJobs(), loadCrmRecords()]);
            } catch (error) {
                handleRequestError(error);
            }
        }

        async function loadCrmRecords() {
            if (!meetingId.value) {
                crmRecords.value = [];
                return;
            }
            crmLoading.value = true;
            try {
                crmRecords.value = await apiRequest(`/api/v1/meetings/${meetingId.value}/crm-sync/records`);
            } catch (error) {
                crmRecords.value = [];
                handleRequestError(error);
            } finally {
                crmLoading.value = false;
            }
        }

        function closeDetail() {
            detailModal.visible = false;
            detailModal.loading = false;
            detailModal.error = "";
            detailModal.payload = null;
            detailModal.type = "job";
            detailModal.title = "任务详情";
        }

        async function openDetail(job) {
            detailModal.visible = true;
            detailModal.loading = true;
            detailModal.error = "";
            detailModal.payload = null;
            detailModal.type = "job";
            detailModal.title = `任务详情 #${job.id}`;

            const jobType = String(job.jobType || "").toUpperCase();

            try {
                if (jobType.includes("ASR")) {
                    detailModal.title = `转写详情 - 任务 #${job.id}`;
                    detailModal.type = "transcript";
                    detailModal.payload = await apiRequest(`/api/v1/meetings/${meetingId.value}/transcript`);
                    return;
                }

                if (jobType.includes("LLM") || jobType.includes("ANALYSIS")) {
                    detailModal.title = `分析详情 - 任务 #${job.id}`;
                    detailModal.type = "analysis";
                    detailModal.payload = await apiRequest(`/api/v1/meetings/${meetingId.value}/analysis/latest`);
                    return;
                }

                if (jobType.includes("CRM")) {
                    detailModal.title = `CRM 同步详情 - 任务 #${job.id}`;
                    detailModal.type = "crm";
                    const records = await apiRequest(`/api/v1/meetings/${meetingId.value}/crm-sync/records`);
                    detailModal.payload = {
                        latest: records.length ? records[0] : null,
                        records
                    };
                    return;
                }

                detailModal.payload = job;
            } catch (error) {
                if (error.code === "TRANSCRIPT_NOT_FOUND") {
                    detailModal.error = "未找到转写结果，请先运行语音转写任务。";
                } else if (error.code === "ANALYSIS_NOT_FOUND") {
                    detailModal.error = "未找到分析结果，请先运行大模型分析任务。";
                } else {
                    detailModal.error = buildErrorMessage(error);
                }
            } finally {
                detailModal.loading = false;
            }
        }

        Vue.watch(
            () => store.activeMeetingId,
            (id) => {
                meetingId.value = id ? String(id) : "";
            }
        );

        Vue.watch(
            meetingId,
            (id) => {
                if (!id) {
                    jobs.value = [];
                    crmRecords.value = [];
                    setActiveMeeting(null);
                    return;
                }
                setActiveMeeting(Number(id));
                loadJobs();
                loadCrmRecords();
            }
        );

        Vue.onMounted(async () => {
            await ensureMeetingOptions(true);
            if (!meetingId.value && store.activeMeetingId) {
                meetingId.value = String(store.activeMeetingId);
            }
            if (!meetingId.value && store.meetingOptions.length) {
                meetingId.value = String(store.meetingOptions[0].id);
            }
            if (meetingId.value) {
                await Promise.all([loadJobs(), loadCrmRecords()]);
            }
        });

        return {
            store,
            meetingId,
            jobsLoading,
            jobs,
            dispatchLimit,
            dispatchResult,
            crmLoading,
            crmRecords,
            crmLatest,
            detailModal,
            canRetry,
            canView,
            loadJobs,
            loadCrmRecords,
            startPipeline,
            dispatchOnce,
            retryJob,
            triggerCrmSync,
            openDetail,
            closeDetail,
            formatTime,
            statusClass,
            displayStatus,
            displayJobType,
            displayIntentionLevel,
            prettyJson,
            toTimecode
        };
    },
    template: `
        <section class="task-page-grid">
            <div class="card section-stack">
                <div class="section-head">
                    <div>
                        <h2>任务流水线</h2>
                        <p class="sub-text">启动流水线任务、调度待处理任务，并查看任务状态。</p>
                    </div>
                </div>

                <div class="form-grid two-col">
                    <label class="field field-span">
                        <span>选择会议</span>
                        <select v-model="meetingId" required>
                            <option value="" disabled>请选择会议</option>
                            <option v-for="meeting in store.meetingOptions" :key="meeting.id" :value="String(meeting.id)">
                                {{ meeting.title }} (#{{ meeting.id }})
                            </option>
                        </select>
                    </label>

                    <div class="form-actions field-span">
                        <button class="btn" type="button" @click="startPipeline" :disabled="!meetingId">启动流水线</button>
                        <button class="btn btn-secondary" type="button" @click="dispatchOnce">调度一次</button>
                        <button class="btn btn-ghost" type="button" @click="loadJobs" :disabled="jobsLoading || !meetingId">刷新任务</button>
                        <label class="inline-field">
                            <span>数量上限</span>
                            <input v-model.number="dispatchLimit" type="number" min="1" max="100">
                        </label>
                    </div>
                </div>

                <div class="surface soft">{{ dispatchResult || '暂无调度结果' }}</div>

                <div v-if="jobsLoading" class="empty-block">任务加载中...</div>
                <div v-if="!jobsLoading && !meetingId" class="empty-block">请先选择会议。</div>
                <div v-if="!jobsLoading && meetingId && !jobs.length" class="empty-block">暂无任务。</div>
                <div v-if="!jobsLoading && meetingId && jobs.length" class="list">
                    <article class="list-item" v-for="job in jobs" :key="job.id">
                        <div class="list-item-head">
                            <p class="list-item-title">{{ displayJobType(job.jobType) }} #{{ job.id }}</p>
                            <span class="tag" :class="statusClass(job.status)">{{ displayStatus(job.status) }}</span>
                        </div>
                        <p class="list-item-meta">重试：{{ job.retryCount ?? 0 }} / {{ job.maxRetryCount ?? 3 }}</p>
                        <p class="list-item-meta">错误：{{ job.errorCode || '-' }} {{ job.errorMessage || '' }}</p>
                        <p class="list-item-meta">更新时间：{{ formatTime(job.updatedAt) }}</p>
                        <div class="form-actions">
                            <button class="btn btn-ghost btn-sm" type="button" @click="retryJob(job.id)" :disabled="!canRetry(job)">重试</button>
                            <button class="btn btn-secondary btn-sm" type="button" @click="openDetail(job)" :disabled="!canView(job)">查看详情</button>
                        </div>
                    </article>
                </div>
            </div>

            <div class="card section-stack">
                <div class="section-head">
                    <div>
                        <h2>CRM 同步</h2>
                        <p class="sub-text">触发 CRM 同步任务，并查看最新同步记录。</p>
                    </div>
                    <div class="form-actions">
                        <button class="btn" type="button" @click="triggerCrmSync" :disabled="!meetingId">触发 CRM 同步</button>
                        <button class="btn btn-secondary" type="button" @click="loadCrmRecords" :disabled="crmLoading || !meetingId">刷新 CRM 记录</button>
                    </div>
                </div>

                <div v-if="crmLoading" class="empty-block">CRM 记录加载中...</div>
                <div v-if="!crmLoading && !meetingId" class="empty-block">请先选择会议。</div>
                <div v-if="!crmLoading && meetingId && !crmLatest" class="empty-block">暂无 CRM 同步结果。</div>
                <div v-if="!crmLoading && meetingId && crmLatest" class="crm-latest">
                    <p><strong>最新记录 #{{ crmLatest.id }}</strong></p>
                    <p>状态：<span class="tag" :class="statusClass(crmLatest.syncStatus)">{{ displayStatus(crmLatest.syncStatus) }}</span></p>
                    <p>目标客户：{{ crmLatest.targetCustomerId || '-' }} | 目标商机：{{ crmLatest.targetOpportunityId || '-' }}</p>
                    <p>错误：{{ crmLatest.errorCode || '-' }} {{ crmLatest.errorMessage || '' }}</p>
                    <p>更新时间：{{ formatTime(crmLatest.updatedAt) }}</p>
                </div>

                <div v-if="crmRecords.length" class="list">
                    <article class="list-item" v-for="record in crmRecords" :key="record.id">
                        <div class="list-item-head">
                            <p class="list-item-title">记录 #{{ record.id }}</p>
                            <span class="tag" :class="statusClass(record.syncStatus)">{{ displayStatus(record.syncStatus) }}</span>
                        </div>
                        <p class="list-item-meta">分析 ID：{{ record.analysisId || '-' }}</p>
                        <p class="list-item-meta">重试：{{ record.retryCount ?? 0 }} / {{ record.maxRetryCount ?? 3 }}</p>
                        <p class="list-item-meta">更新时间：{{ formatTime(record.updatedAt) }}</p>
                    </article>
                </div>
            </div>

            <div v-if="detailModal.visible" class="modal-mask" @click.self="closeDetail">
                <div class="modal-card modal-large">
                    <div class="section-head compact">
                        <h3>{{ detailModal.title }}</h3>
                        <button class="btn btn-ghost btn-sm" type="button" @click="closeDetail">关闭</button>
                    </div>

                    <div v-if="detailModal.loading" class="empty-block">加载中...</div>
                    <div v-if="!detailModal.loading && detailModal.error" class="empty-block error">{{ detailModal.error }}</div>

                    <template v-if="!detailModal.loading && !detailModal.error && detailModal.type === 'transcript'">
                        <div class="surface soft">
                            提供方：{{ detailModal.payload.provider || '-' }} |
                            语言：{{ detailModal.payload.language || '-' }} |
                            时长：{{ detailModal.payload.durationSeconds ?? '-' }} 秒 |
                            字数：{{ detailModal.payload.wordCount ?? '-' }}
                        </div>
                        <div class="surface prose">{{ detailModal.payload.fullText || '暂无转写文本' }}</div>
                        <div class="list" v-if="detailModal.payload.segments && detailModal.payload.segments.length">
                            <article class="list-item" v-for="segment in detailModal.payload.segments" :key="segment.segmentIndex">
                                <div class="list-item-head">
                                    <p class="list-item-title">片段 #{{ segment.segmentIndex }}</p>
                                    <span class="tag">{{ toTimecode(segment.startTimeMs) }} - {{ toTimecode(segment.endTimeMs) }}</span>
                                </div>
                                <p class="list-item-meta">{{ segment.text || '-' }}</p>
                            </article>
                        </div>
                    </template>

                    <template v-if="!detailModal.loading && !detailModal.error && detailModal.type === 'analysis'">
                        <div class="detail-grid">
                            <p><strong>状态：</strong> {{ displayStatus(detailModal.payload.status) }}</p>
                            <p><strong>意向等级：</strong> {{ displayIntentionLevel(detailModal.payload.intentionLevel) }}</p>
                            <p><strong>摘要：</strong> {{ detailModal.payload.summary || '-' }}</p>
                            <p><strong>客户需求：</strong> {{ detailModal.payload.customerNeeds || '-' }}</p>
                            <p><strong>建议：</strong> {{ detailModal.payload.suggestions || '-' }}</p>
                        </div>
                        <div class="surface prose">
                            <p><strong>待办事项</strong></p>
                            <pre class="mono-block">{{ prettyJson(detailModal.payload.actionItems) }}</pre>
                            <p><strong>风险标签</strong></p>
                            <pre class="mono-block">{{ prettyJson(detailModal.payload.riskTags) }}</pre>
                        </div>
                    </template>

                    <template v-if="!detailModal.loading && !detailModal.error && detailModal.type === 'crm'">
                        <div class="surface soft" v-if="detailModal.payload && detailModal.payload.latest">
                            最新记录 #{{ detailModal.payload.latest.id }} | 状态：{{ displayStatus(detailModal.payload.latest.syncStatus) }}
                        </div>
                        <div v-if="detailModal.payload && detailModal.payload.records && detailModal.payload.records.length" class="list">
                            <article class="list-item" v-for="record in detailModal.payload.records" :key="record.id">
                                <p class="list-item-title">记录 #{{ record.id }}</p>
                                <p class="list-item-meta">状态：{{ displayStatus(record.syncStatus) }}</p>
                                <p class="list-item-meta">目标客户：{{ record.targetCustomerId || '-' }} | 目标商机：{{ record.targetOpportunityId || '-' }}</p>
                                <p class="list-item-meta">更新时间：{{ formatTime(record.updatedAt) }}</p>
                            </article>
                        </div>
                        <div v-if="!(detailModal.payload && detailModal.payload.records && detailModal.payload.records.length)" class="empty-block">详情中暂无 CRM 记录。</div>
                    </template>

                    <template v-if="!detailModal.loading && !detailModal.error && detailModal.type !== 'transcript' && detailModal.type !== 'analysis' && detailModal.type !== 'crm'">
                        <pre class="mono-block">{{ prettyJson(detailModal.payload) }}</pre>
                    </template>
                </div>
            </div>
        </section>
    `
};

const RootApp = {
    setup() {
        return {
            store
        };
    },
    template: `
        <div>
            <div class="ambient-bg" aria-hidden="true"></div>
            <router-view></router-view>
            <div class="toast" :class="[store.toast.visible ? 'show' : '', store.toast.type]">{{ store.toast.text }}</div>
        </div>
    `
};

const routes = [
    {
        path: "/login",
        component: AuthPage
    },
    {
        path: "/",
        component: AppLayout,
        meta: { requiresAuth: true },
        children: [
            { path: "", redirect: "/meetings" },
            { path: "meetings", component: MeetingsPage },
            { path: "uploads", component: UploadPage },
            { path: "tasks", component: TaskPage }
        ]
    },
    {
        path: "/:pathMatch(.*)*",
        redirect: "/meetings"
    }
];

const router = VueRouter.createRouter({
    history: VueRouter.createWebHashHistory(),
    routes
});

router.beforeEach((to) => {
    const requiresAuth = to.matched.some((record) => record.meta && record.meta.requiresAuth);
    if (requiresAuth && !store.token) {
        return "/login";
    }
    if (to.path === "/login" && store.token) {
        return "/meetings";
    }
    return true;
});

const app = Vue.createApp(RootApp);
app.use(router);
app.mount("#app");

