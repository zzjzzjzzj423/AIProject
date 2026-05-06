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
        return "Request failed";
    }
    if (error.code) {
        return `[${error.code}] ${error.message || "Request failed"}`;
    }
    return error.message || "Request failed";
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
            const timeoutError = new Error(`Request timeout after ${timeoutMs}ms`);
            timeoutError.status = 0;
            timeoutError.code = "REQUEST_TIMEOUT";
            timeoutError.retryable = true;
            throw timeoutError;
        }
        const networkError = new Error((cause && cause.message) || "Network request failed");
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
    if (value.includes("SUCCESS") || value.includes("COMPLETED") || value.includes("SYNCED")) {
        return "success";
    }
    if (value.includes("FAILED") || value.includes("ERROR") || value.includes("TIMEOUT")) {
        return "fail";
    }
    if (value.includes("RUNNING") || value.includes("PROCESSING") || value.includes("RETRY") || value.includes("PENDING")) {
        return "warn";
    }
    return "";
}

function isSuccessStatus(status) {
    if (!status) {
        return false;
    }
    const value = String(status).toUpperCase();
    return value.includes("SUCCESS") || value.includes("COMPLETED") || value.includes("SYNCED");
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
    if (!fileType) {
        return "Auto";
    }
    return fileType;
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
        throw new Error("No file selected");
    }
    if (!window.crypto || !window.crypto.subtle) {
        throw new Error("Browser does not support SHA-256");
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
    const error = new Error("File metadata ACK invalid: missing fileId");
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
    throw lastError || new Error("File metadata commit failed");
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
                showToast("Login successful", "success");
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
                showToast("Registration successful", "success");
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
                <p class="eyebrow">AI Meeting Platform</p>
                <h1>Sign In</h1>
                <p class="subtitle">Manage meetings, upload files, run AI pipeline tasks, and sync CRM records.</p>

                <div class="auth-tabs">
                    <button class="tab-btn" :class="{ active: mode === 'login' }" @click="mode = 'login'" type="button">Login</button>
                    <button class="tab-btn" :class="{ active: mode === 'register' }" @click="mode = 'register'" type="button">Register</button>
                </div>

                <form v-if="mode === 'login'" class="form-grid" @submit.prevent="login">
                    <label class="field">
                        <span>Username</span>
                        <input v-model.trim="loginForm.username" type="text" maxlength="32" required>
                    </label>
                    <label class="field">
                        <span>Password</span>
                        <input v-model="loginForm.password" type="password" maxlength="64" required>
                    </label>
                    <button class="btn" type="submit" :disabled="loading">{{ loading ? 'Submitting...' : 'Login' }}</button>
                </form>

                <form v-if="mode === 'register'" class="form-grid" @submit.prevent="register">
                    <label class="field">
                        <span>Username</span>
                        <input v-model.trim="registerForm.username" type="text" minlength="4" maxlength="32" required>
                    </label>
                    <label class="field">
                        <span>Password</span>
                        <input v-model="registerForm.password" type="password" minlength="6" maxlength="64" required>
                    </label>
                    <label class="field">
                        <span>Real Name</span>
                        <input v-model.trim="registerForm.realName" type="text" maxlength="64" required>
                    </label>
                    <label class="field">
                        <span>Role</span>
                        <select v-model="registerForm.role" required>
                            <option value="SALES">SALES</option>
                            <option value="MANAGER">MANAGER</option>
                            <option value="ADMIN">ADMIN</option>
                        </select>
                    </label>
                    <button class="btn" type="submit" :disabled="loading">{{ loading ? 'Submitting...' : 'Register' }}</button>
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
                return "Not logged in";
            }
            const name = store.currentUser.realName || store.currentUser.username;
            return `${name} (${store.currentUser.role})`;
        });

        const activeMeetingLabel = Vue.computed(() => {
            if (!store.activeMeetingId) {
                return "No active meeting";
            }
            const meeting = store.meetingOptions.find((item) => Number(item.id) === Number(store.activeMeetingId));
            return meeting ? `${meeting.title} (#${meeting.id})` : `#${store.activeMeetingId}`;
        });

        async function logout() {
            clearAuth();
            setActiveMeeting(null);
            store.meetingOptions = [];
            showToast("Logged out", "success");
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
                        <p class="eyebrow">AI Meeting Platform</p>
                        <p class="brand-title">Meeting Processing Console</p>
                    </div>
                </div>

                <nav class="main-nav">
                    <router-link to="/meetings" class="nav-link">Meetings</router-link>
                    <router-link to="/uploads" class="nav-link">Uploads</router-link>
                    <router-link to="/tasks" class="nav-link">Tasks</router-link>
                </nav>

                <div class="topbar-meta">
                    <span class="chip">{{ userLabel }}</span>
                    <span class="chip chip-highlight">Current meeting: {{ activeMeetingLabel }}</span>
                    <button class="btn btn-ghost btn-sm" type="button" @click="logout">Logout</button>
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
            showToast(`闂佽娴烽幊鎾诲箟闄囬妵鎰板礃椤旂厧鐎棅顐㈡处缁嬫垹绮婚弻銉︾厪闊洦娲栧瓭闂佺粯鎸搁崐鎼佹箒闂佺绻樺Λ鎸庣閵徛颁簻?#${id}`, "success");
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
                showToast(`婵犵數鍋炲娆撳触鐎ｎ偆鈹嶆繛宸憾閺佸﹪鏌涘☉娆愮稇缂佲偓閸℃绠鹃柟瀵稿剱閻掔晫绱掗幉瀣暤闁哄瞼鍠撻埀顒佺⊕閿氬┑顔兼搐閳规垿顢欓悾灞惧垱闂?{created.meetingNo}`, "success");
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
            statusClass
        };
    },
    template: `
        <section class="card section-stack">
            <div class="section-head">
                <div>
                    <h2>Meetings</h2>
                    <p class="sub-text">View all meetings, switch active meeting, and create new meetings.</p>
                </div>
                <button class="btn" type="button" @click="openCreateModal">Create Meeting</button>
            </div>

            <div class="section-head compact">
                <p class="sub-text">Page {{ page }} / {{ maxPage }}, total {{ total }} records</p>
                <div class="form-actions">
                    <button class="btn btn-secondary" type="button" @click="loadMeetings(page)" :disabled="loading">Refresh</button>
                    <button class="btn btn-ghost" type="button" @click="loadMeetings(page - 1)" :disabled="loading || page <= 1">Prev</button>
                    <button class="btn btn-ghost" type="button" @click="loadMeetings(page + 1)" :disabled="loading || page >= maxPage">Next</button>
                </div>
            </div>

            <div v-if="!meetings.length" class="empty-block">No meeting records yet.</div>
            <div v-if="meetings.length" class="list">
                <article class="list-item" v-for="meeting in meetings" :key="meeting.id">
                    <div class="list-item-head">
                        <p class="list-item-title">{{ meeting.title }} ({{ meeting.meetingNo }})</p>
                        <div class="form-actions">
                            <span class="tag" :class="statusClass(meeting.status)">{{ meeting.status || '-' }}</span>
                            <button class="btn btn-ghost btn-sm" type="button" @click="chooseMeeting(meeting.id)">
                                {{ Number(store.activeMeetingId) === Number(meeting.id) ? 'Active' : 'Set active' }}
                            </button>
                        </div>
                    </div>
                    <p class="list-item-meta">Customer: {{ meeting.customerName }} | Source: {{ meeting.sourceType }}</p>
                    <p class="list-item-meta">Analysis: {{ meeting.analysisStatus || '-' }} | CRM: {{ meeting.crmSyncStatus || '-' }}</p>
                    <p class="list-item-meta">Meeting time: {{ formatTime(meeting.meetingTime) }} | Created at: {{ formatTime(meeting.createdAt) }}</p>
                </article>
            </div>

            <div class="card nested-card">
                <div class="section-head compact">
                    <h3>Active Meeting Detail</h3>
                </div>
                <div v-if="detailLoading" class="empty-block">Loading...</div>
                <div v-if="!detailLoading && !selectedMeeting" class="empty-block">Please set one meeting as active first.</div>
                <div v-if="!detailLoading && selectedMeeting" class="detail-grid">
                    <p><strong>Title:</strong> {{ selectedMeeting.title }}</p>
                    <p><strong>Meeting No:</strong> {{ selectedMeeting.meetingNo }}</p>
                    <p><strong>Customer:</strong> {{ selectedMeeting.customerName }}</p>
                    <p><strong>Source:</strong> {{ selectedMeeting.sourceType }}</p>
                    <p><strong>Sales User ID:</strong> {{ selectedMeeting.salesUserId }}</p>
                    <p><strong>Created By:</strong> {{ selectedMeeting.createdBy }}</p>
                    <p><strong>Status:</strong> {{ selectedMeeting.status || '-' }}</p>
                    <p><strong>Meeting Time:</strong> {{ formatTime(selectedMeeting.meetingTime) }}</p>
                </div>
            </div>

            <div v-if="showCreateModal" class="modal-mask" @click.self="closeCreateModal">
                <div class="modal-card">
                    <div class="section-head compact">
                        <h3>Create Meeting</h3>
                        <button class="btn btn-ghost btn-sm" type="button" @click="closeCreateModal">Close</button>
                    </div>
                    <form class="form-grid two-col" @submit.prevent="submitCreate">
                        <label class="field">
                            <span>Title</span>
                            <input v-model.trim="createForm.title" type="text" maxlength="255" required>
                        </label>
                        <label class="field">
                            <span>Customer Name</span>
                            <input v-model.trim="createForm.customerName" type="text" maxlength="255" required>
                        </label>
                        <label class="field">
                            <span>Sales User ID</span>
                            <input v-model="createForm.salesUserId" type="number" min="1" required>
                        </label>
                        <label class="field">
                            <span>Created By ID</span>
                            <input v-model="createForm.createdBy" type="number" min="1" required>
                        </label>
                        <label class="field">
                            <span>Meeting Time</span>
                            <input v-model="createForm.meetingTime" type="datetime-local" required>
                        </label>
                        <label class="field">
                            <span>Source Type</span>
                            <select v-model="createForm.sourceType" required>
                                <option value="AUDIO">AUDIO</option>
                                <option value="VIDEO">VIDEO</option>
                            </select>
                        </label>
                        <div class="modal-actions">
                            <button class="btn btn-secondary" type="button" @click="closeCreateModal">Cancel</button>
                            <button class="btn" type="submit" :disabled="creating">{{ creating ? 'Creating...' : 'Create Meeting' }}</button>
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
                showToast("Please select a meeting first", "error");
                return;
            }
            if (!uploadForm.file) {
                showToast("Please select a file first", "error");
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
                    showToast("File already exists, reused existing metadata", "success");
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
                    throw new Error("Presigned upload response missing objectKey");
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
                    throw new Error(text || `MinIO 婵犵數鍋為崹鍫曞箰閹间焦鏅濋柨婵嗘处椤洟鏌ら幖浣规锭缂佸墎鍋ゅ鍫曞醇椤愵澀鍑介悶?(${uploadResponse.status})`);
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
                showToast(`Upload committed (fileId=${committed.id})`, "success");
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
                    throw new Error("Download URL missing");
                }
                const link = document.createElement("a");
                link.href = url;
                link.target = "_blank";
                link.rel = "noopener";
                document.body.appendChild(link);
                link.click();
                link.remove();
                showToast("Download started", "success");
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
            statusClass
        };
    },
    template: `
        <section class="card section-stack">
            <div class="section-head">
                <div>
                    <h2>File Upload</h2>
                    <p class="sub-text">Upload audio/video files for the selected meeting.</p>
                </div>
            </div>

            <form class="form-grid two-col" @submit.prevent="submitUpload">
                <label class="field field-span">
                    <span>Select Meeting</span>
                    <select v-model="meetingId" required>
                        <option value="" disabled>Please choose a meeting</option>
                        <option v-for="meeting in store.meetingOptions" :key="meeting.id" :value="String(meeting.id)">
                            {{ meeting.title }} (#{{ meeting.id }})
                        </option>
                    </select>
                </label>

                <label class="field field-span">
                    <span>Select File</span>
                    <input ref="fileInputRef" type="file" @change="onChooseFile" required>
                </label>

                <label class="field">
                    <span>File Type (optional)</span>
                    <select v-model="uploadForm.fileType">
                        <option value="">Auto detect</option>
                        <option value="ORIGINAL_AUDIO">ORIGINAL_AUDIO</option>
                        <option value="ORIGINAL_VIDEO">ORIGINAL_VIDEO</option>
                        <option value="EXTRACTED_AUDIO">EXTRACTED_AUDIO</option>
                    </select>
                </label>

                <label class="field">
                    <span>Uploaded By ID (optional)</span>
                    <input v-model="uploadForm.uploadedBy" type="number" min="1">
                </label>

                <label class="field">
                    <span>Duration Seconds (optional)</span>
                    <input v-model="uploadForm.durationSeconds" type="number" min="0">
                </label>

                <div class="upload-actions">
                    <button class="btn btn-secondary" type="button" @click="loadFiles" :disabled="filesLoading || !meetingId">Refresh Files</button>
                    <button class="btn" type="submit" :disabled="uploading">{{ uploading ? 'Uploading...' : 'Upload File' }}</button>
                </div>
            </form>

            <div class="section-head compact">
                <h3>Uploaded Files</h3>
            </div>

            <div v-if="filesLoading" class="empty-block">Loading files...</div>
            <div v-if="!filesLoading && !meetingId" class="empty-block">Please choose a meeting first.</div>
            <div v-if="!filesLoading && meetingId && !files.length" class="empty-block">No uploaded files yet.</div>
            <div v-if="!filesLoading && meetingId && files.length" class="list">
                <article class="list-item" v-for="file in files" :key="file.id">
                    <div class="list-item-head">
                        <p class="list-item-title">{{ file.fileName }}</p>
                        <div class="form-actions">
                            <span class="tag">{{ fileTypeLabel(file.fileType) }}</span>
                            <span class="tag" :class="statusClass(file.uploadStatus)">{{ file.uploadStatus || '-' }}</span>
                        </div>
                    </div>
                    <p class="list-item-meta">Size: {{ file.fileSize || 0 }} bytes | MIME: {{ file.mimeType || '-' }}</p>
                    <p class="list-item-meta">Duration: {{ file.durationSeconds ?? '-' }}s | Uploaded at: {{ formatTime(file.createdAt) }}</p>
                    <div class="form-actions">
                        <button class="btn btn-ghost btn-sm" type="button" @click="downloadFile(file)">Download</button>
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
            title: "Task Detail",
            type: "job",
            error: "",
            payload: null,
            transcriptPayload: null,
            focusSegmentId: null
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
                showToast("Please select a meeting first", "error");
                return;
            }
            try {
                const result = await apiRequest(`/api/v1/meetings/${meetingId.value}/pipeline/start`, {
                    method: "POST"
                });
                showToast(`Pipeline started, created ${result.length || 0} jobs`, "success");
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
                dispatchResult.value = `requested=${result.requested}, picked=${result.picked}, succeeded=${result.succeeded}, failed=${result.failed}, skipped=${result.skipped}`;
                showToast("Dispatch completed", "success");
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
                showToast(`Job ${jobId} moved to retry queue`, "success");
                await loadJobs();
            } catch (error) {
                handleRequestError(error);
            }
        }

        async function triggerCrmSync() {
            if (!meetingId.value) {
                showToast("Please select a meeting first", "error");
                return;
            }
            try {
                await apiRequest(`/api/v1/meetings/${meetingId.value}/crm-sync/trigger`, {
                    method: "POST"
                });
                showToast("CRM sync job queued", "success");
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
            detailModal.transcriptPayload = null;
            detailModal.focusSegmentId = null;
            detailModal.type = "job";
            detailModal.title = "Task Detail";
        }

        async function openDetail(job) {
            detailModal.visible = true;
            detailModal.loading = true;
            detailModal.error = "";
            detailModal.payload = null;
            detailModal.transcriptPayload = null;
            detailModal.focusSegmentId = null;
            detailModal.type = "job";
            detailModal.title = `婵犵數鍋涢顓熸叏妤ｅ喚鏁嬬憸搴ㄥ箞閵娾晜鍋勯柣鎴灻悵浼存⒑閹稿孩顥嗘俊顐㈠瀹?#${job.id}`;

            const jobType = String(job.jobType || "").toUpperCase();

            try {
                if (jobType.includes("ASR")) {
                    detailModal.title = `闂備礁鎼ˇ閬嶅磿閹版澘绀堟繛鍡樻尭閻ゎ噣鏌熼幑鎰靛殭闁哄绶氶弻锝呂旈埀顒勬偋閸℃瑧鐭?- 婵犵數鍋涢顓熸叏妤ｅ喚鏁嬬憸搴ㄥ箞?#${job.id}`;
                    detailModal.type = "transcript";
                    detailModal.payload = await apiRequest(`/api/v1/meetings/${meetingId.value}/transcript`);
                    detailModal.transcriptPayload = detailModal.payload;
                    detailModal.focusSegmentId = null;
                    return;
                }

                if (jobType.includes("LLM") || jobType.includes("ANALYSIS")) {
                    detailModal.title = `闂傚倷绀侀幉锛勬暜閹烘嚦娑樷枎閹炬潙鈧潧霉閻樺樊鍎忛柡瀣╃窔閺岋絽螖閳ь剟鎮ч崱娆戠焾?- 婵犵數鍋涢顓熸叏妤ｅ喚鏁嬬憸搴ㄥ箞?#${job.id}`;
                    detailModal.type = "analysis";
                    detailModal.payload = await apiRequest(`/api/v1/meetings/${meetingId.value}/analysis/latest`);
                    try {
                        detailModal.transcriptPayload = await apiRequest(`/api/v1/meetings/${meetingId.value}/transcript`);
                    } catch (ignoredError) {
                        detailModal.transcriptPayload = null;
                    }
                    return;
                }

                if (jobType.includes("CRM")) {
                    detailModal.title = `CRM 闂傚倷绀侀幉锟犳嚌妤ｅ啫瀚夋い鎺戝閺佸棝鏌ｉ幇顒備粵閻庢碍宀搁弻銊╁籍閸ヮ煈妫勯梺?- 婵犵數鍋涢顓熸叏妤ｅ喚鏁嬬憸搴ㄥ箞?#${job.id}`;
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
                    detailModal.error = "Transcript not found. Run ASR_TRANSCRIBE first.";
                } else if (error.code === "ANALYSIS_NOT_FOUND") {
                    detailModal.error = "Analysis not found. Run LLM_ANALYSIS first.";
                } else {
                    detailModal.error = buildErrorMessage(error);
                }
            } finally {
                detailModal.loading = false;
            }
        }

        function evidenceFieldLabel(fieldName) {
            const key = String(fieldName || "").toLowerCase();
            if (key === "summary") {
                return "Summary Evidence";
            }
            if (key === "customer_needs") {
                return "Customer Needs Evidence";
            }
            if (key === "suggestions") {
                return "Suggestions Evidence";
            }
            if (key === "action_items") {
                return "Action Items Evidence";
            }
            if (key === "risk_tags") {
                return "Risk Tags Evidence";
            }
            if (key === "planner_evidence") {
                return "Planner Evidence";
            }
            if (key === "open_question") {
                return "Open Question";
            }
            return fieldName || "Evidence";
        }

        function hasEvidenceTime(evidence) {
            return Number.isFinite(Number(evidence && evidence.startTimeMs))
                && Number.isFinite(Number(evidence && evidence.endTimeMs));
        }

        function canJumpToEvidence(evidence) {
            if (!evidence) {
                return false;
            }
            if (Number(evidence.transcriptSegmentId) > 0) {
                return true;
            }
            return hasEvidenceTime(evidence);
        }

        function findTranscriptSegmentByEvidence(transcript, evidence) {
            if (!transcript || !Array.isArray(transcript.segments) || !evidence) {
                return null;
            }
            if (Number(evidence.transcriptSegmentId) > 0) {
                const byId = transcript.segments.find((segment) => Number(segment.id) === Number(evidence.transcriptSegmentId));
                if (byId) {
                    return byId;
                }
            }
            if (hasEvidenceTime(evidence)) {
                const byTime = transcript.segments.find((segment) =>
                    Number(segment.startTimeMs) === Number(evidence.startTimeMs)
                    && Number(segment.endTimeMs) === Number(evidence.endTimeMs)
                );
                if (byTime) {
                    return byTime;
                }
            }
            return null;
        }

        async function ensureTranscriptForDetail() {
            if (detailModal.transcriptPayload && Array.isArray(detailModal.transcriptPayload.segments)) {
                return detailModal.transcriptPayload;
            }
            if (!meetingId.value) {
                return null;
            }
            try {
                detailModal.transcriptPayload = await apiRequest(`/api/v1/meetings/${meetingId.value}/transcript`);
                return detailModal.transcriptPayload;
            } catch (error) {
                handleRequestError(error);
                return null;
            }
        }

        async function jumpToEvidenceSegment(evidence) {
            if (!canJumpToEvidence(evidence)) {
                showToast("No linked transcript segment for this evidence", "error");
                return;
            }
            const transcript = await ensureTranscriptForDetail();
            if (!transcript) {
                return;
            }
            const targetSegment = findTranscriptSegmentByEvidence(transcript, evidence);
            detailModal.type = "transcript";
            detailModal.title = "Transcript Detail";
            detailModal.payload = transcript;
            detailModal.focusSegmentId = targetSegment && Number(targetSegment.id) > 0
                ? Number(targetSegment.id)
                : null;

            if (!targetSegment || !detailModal.focusSegmentId) {
                showToast("Transcript loaded, but target segment was not found", "error");
                return;
            }
            await Vue.nextTick();
            const element = document.getElementById(`segment-card-${detailModal.focusSegmentId}`);
            if (element && typeof element.scrollIntoView === "function") {
                element.scrollIntoView({ behavior: "smooth", block: "center" });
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
            prettyJson,
            toTimecode,
            evidenceFieldLabel,
            hasEvidenceTime,
            canJumpToEvidence,
            jumpToEvidenceSegment
        };
    },
    template: `
        <section class="task-page-grid">
            <div class="card section-stack">
                <div class="section-head">
                    <div>
                        <h2>Task Pipeline</h2>
                        <p class="sub-text">Start pipeline jobs, dispatch pending jobs, and review job status.</p>
                    </div>
                </div>

                <div class="form-grid two-col">
                    <label class="field field-span">
                        <span>Select Meeting</span>
                        <select v-model="meetingId" required>
                            <option value="" disabled>Please choose a meeting</option>
                            <option v-for="meeting in store.meetingOptions" :key="meeting.id" :value="String(meeting.id)">
                                {{ meeting.title }} (#{{ meeting.id }})
                            </option>
                        </select>
                    </label>

                    <div class="form-actions field-span">
                        <button class="btn" type="button" @click="startPipeline" :disabled="!meetingId">Start Pipeline</button>
                        <button class="btn btn-secondary" type="button" @click="dispatchOnce">Dispatch Once</button>
                        <button class="btn btn-ghost" type="button" @click="loadJobs" :disabled="jobsLoading || !meetingId">Refresh Jobs</button>
                        <label class="inline-field">
                            <span>limit</span>
                            <input v-model.number="dispatchLimit" type="number" min="1" max="100">
                        </label>
                    </div>
                </div>

                <div class="surface soft">{{ dispatchResult || 'No dispatch result yet' }}</div>

                <div v-if="jobsLoading" class="empty-block">Loading jobs...</div>
                <div v-if="!jobsLoading && !meetingId" class="empty-block">Please choose a meeting first.</div>
                <div v-if="!jobsLoading && meetingId && !jobs.length" class="empty-block">No jobs found.</div>
                <div v-if="!jobsLoading && meetingId && jobs.length" class="list">
                    <article class="list-item" v-for="job in jobs" :key="job.id">
                        <div class="list-item-head">
                            <p class="list-item-title">{{ job.jobType }} #{{ job.id }}</p>
                            <span class="tag" :class="statusClass(job.status)">{{ job.status || '-' }}</span>
                        </div>
                        <p class="list-item-meta">Retry: {{ job.retryCount ?? 0 }} / {{ job.maxRetryCount ?? 3 }}</p>
                        <p class="list-item-meta">Error: {{ job.errorCode || '-' }} {{ job.errorMessage || '' }}</p>
                        <p class="list-item-meta">Updated at: {{ formatTime(job.updatedAt) }}</p>
                        <div class="form-actions">
                            <button class="btn btn-ghost btn-sm" type="button" @click="retryJob(job.id)" :disabled="!canRetry(job)">Retry</button>
                            <button class="btn btn-secondary btn-sm" type="button" @click="openDetail(job)" :disabled="!canView(job)">View Detail</button>
                        </div>
                    </article>
                </div>
            </div>

            <div class="card section-stack">
                <div class="section-head">
                    <div>
                        <h2>CRM Sync</h2>
                        <p class="sub-text">Trigger CRM sync tasks and inspect latest sync records.</p>
                    </div>
                    <div class="form-actions">
                        <button class="btn" type="button" @click="triggerCrmSync" :disabled="!meetingId">Trigger CRM Sync</button>
                        <button class="btn btn-secondary" type="button" @click="loadCrmRecords" :disabled="crmLoading || !meetingId">Refresh CRM Records</button>
                    </div>
                </div>

                <div v-if="crmLoading" class="empty-block">Loading CRM records...</div>
                <div v-if="!crmLoading && !meetingId" class="empty-block">Please choose a meeting first.</div>
                <div v-if="!crmLoading && meetingId && !crmLatest" class="empty-block">No CRM sync result yet.</div>
                <div v-if="!crmLoading && meetingId && crmLatest" class="crm-latest">
                    <p><strong>Latest record #{{ crmLatest.id }}</strong></p>
                    <p>Status: <span class="tag" :class="statusClass(crmLatest.syncStatus)">{{ crmLatest.syncStatus || '-' }}</span></p>
                    <p>Target customer: {{ crmLatest.targetCustomerId || '-' }} | Target opportunity: {{ crmLatest.targetOpportunityId || '-' }}</p>
                    <p>Error: {{ crmLatest.errorCode || '-' }} {{ crmLatest.errorMessage || '' }}</p>
                    <p>Updated at: {{ formatTime(crmLatest.updatedAt) }}</p>
                </div>

                <div v-if="crmRecords.length" class="list">
                    <article class="list-item" v-for="record in crmRecords" :key="record.id">
                        <div class="list-item-head">
                            <p class="list-item-title">Record #{{ record.id }}</p>
                            <span class="tag" :class="statusClass(record.syncStatus)">{{ record.syncStatus || '-' }}</span>
                        </div>
                        <p class="list-item-meta">analysisId: {{ record.analysisId || '-' }}</p>
                        <p class="list-item-meta">retry: {{ record.retryCount ?? 0 }} / {{ record.maxRetryCount ?? 3 }}</p>
                        <p class="list-item-meta">Updated at: {{ formatTime(record.updatedAt) }}</p>
                    </article>
                </div>
            </div>

            <div v-if="detailModal.visible" class="modal-mask" @click.self="closeDetail">
                <div class="modal-card modal-large">
                    <div class="section-head compact">
                        <h3>{{ detailModal.title }}</h3>
                        <button class="btn btn-ghost btn-sm" type="button" @click="closeDetail">Close</button>
                    </div>

                    <div v-if="detailModal.loading" class="empty-block">Loading...</div>
                    <div v-if="!detailModal.loading && detailModal.error" class="empty-block error">{{ detailModal.error }}</div>

                    <template v-if="!detailModal.loading && !detailModal.error && detailModal.type === 'transcript'">
                        <div class="surface soft">
                            provider: {{ detailModal.payload.provider || '-' }} |
                            language: {{ detailModal.payload.language || '-' }} |
                            duration: {{ detailModal.payload.durationSeconds ?? '-' }}s |
                            words: {{ detailModal.payload.wordCount ?? '-' }}
                        </div>
                        <div class="surface prose">{{ detailModal.payload.fullText || 'No transcript text' }}</div>
                        <div class="list" v-if="detailModal.payload.segments && detailModal.payload.segments.length">
                            <article
                                class="list-item"
                                :class="{ 'segment-focused': detailModal.focusSegmentId && Number(segment.id) === Number(detailModal.focusSegmentId) }"
                                :id="'segment-card-' + segment.id"
                                v-for="segment in detailModal.payload.segments"
                                :key="segment.segmentIndex"
                            >
                                <div class="list-item-head">
                                    <p class="list-item-title">Segment #{{ segment.segmentIndex }}</p>
                                    <span class="tag">{{ toTimecode(segment.startTimeMs) }} - {{ toTimecode(segment.endTimeMs) }}</span>
                                </div>
                                <p class="list-item-meta">{{ segment.text || '-' }}</p>
                            </article>
                        </div>
                    </template>

                    <template v-if="!detailModal.loading && !detailModal.error && detailModal.type === 'analysis'">
                        <div class="detail-grid">
                            <p><strong>Status:</strong> {{ detailModal.payload.status || '-' }}</p>
                            <p><strong>Intention Level:</strong> {{ detailModal.payload.intentionLevel || '-' }}</p>
                            <p><strong>Summary:</strong> {{ detailModal.payload.summary || '-' }}</p>
                            <p><strong>Customer Needs:</strong> {{ detailModal.payload.customerNeeds || '-' }}</p>
                            <p><strong>Suggestions:</strong> {{ detailModal.payload.suggestions || '-' }}</p>
                        </div>
                        <div class="surface prose">
                            <p><strong>Action Items</strong></p>
                            <pre class="mono-block">{{ prettyJson(detailModal.payload.actionItems) }}</pre>
                            <p><strong>Risk Tags</strong></p>
                            <pre class="mono-block">{{ prettyJson(detailModal.payload.riskTags) }}</pre>
                        </div>
                        <div v-if="detailModal.payload.evidence && detailModal.payload.evidence.length" class="surface">
                            <p><strong>Evidence Segments</strong></p>
                            <div class="list">
                                <article class="list-item evidence-item" v-for="evidence in detailModal.payload.evidence" :key="evidence.id">
                                    <div class="list-item-head">
                                        <p class="list-item-title">{{ evidenceFieldLabel(evidence.fieldName) }}</p>
                                        <span v-if="hasEvidenceTime(evidence)" class="tag">
                                            {{ toTimecode(evidence.startTimeMs) }} - {{ toTimecode(evidence.endTimeMs) }}
                                        </span>
                                        <span v-else class="tag">No timestamp</span>
                                    </div>
                                    <p class="list-item-meta">{{ evidence.evidenceText || '-' }}</p>
                                    <div class="form-actions">
                                        <button
                                            class="btn btn-ghost btn-sm"
                                            type="button"
                                            @click="jumpToEvidenceSegment(evidence)"
                                            :disabled="!canJumpToEvidence(evidence)"
                                        >
                                            Jump to transcript segment
                                        </button>
                                    </div>
                                </article>
                            </div>
                        </div>
                        <div v-if="!detailModal.payload.evidence || !detailModal.payload.evidence.length" class="empty-block">
                            No evidence segments found for this analysis.
                        </div>
                    </template>

                    <template v-if="!detailModal.loading && !detailModal.error && detailModal.type === 'crm'">
                        <div class="surface soft" v-if="detailModal.payload && detailModal.payload.latest">
                            latest #{{ detailModal.payload.latest.id }} | status: {{ detailModal.payload.latest.syncStatus || '-' }}
                        </div>
                        <div v-if="detailModal.payload && detailModal.payload.records && detailModal.payload.records.length" class="list">
                            <article class="list-item" v-for="record in detailModal.payload.records" :key="record.id">
                                <p class="list-item-title">Record #{{ record.id }}</p>
                                <p class="list-item-meta">Status: {{ record.syncStatus || '-' }}</p>
                                <p class="list-item-meta">Target customer: {{ record.targetCustomerId || '-' }} | Target opportunity: {{ record.targetOpportunityId || '-' }}</p>
                                <p class="list-item-meta">Updated at: {{ formatTime(record.updatedAt) }}</p>
                            </article>
                        </div>
                        <div v-if="!(detailModal.payload && detailModal.payload.records && detailModal.payload.records.length)" class="empty-block">No CRM records in detail payload.</div>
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

