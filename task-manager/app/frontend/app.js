"use strict";

// 認証コード + PKCE。JWTはsessionStorage/localStorageに保存せずメモリ内でのみ保持する。
const $ = (id) => document.getElementById(id);
const CONFIG_KEY = "aws01_frontend_config";
const STATE_KEY = "aws01_frontend_pkce_state";
const VERIFIER_KEY = "aws01_frontend_pkce_verifier";
// CloudFrontで配信する場合は、自分の発行済みオリジンに置き換える。
const CLOUDFRONT_ORIGIN = "https://task-manager.example.invalid";
const LOCAL_ORIGIN = "http://localhost:3000";
const ALLOWED_ORIGINS = new Set([CLOUDFRONT_ORIGIN, LOCAL_ORIGIN]);

let accessToken = null;
let fetchedTasks = [];
let editingTaskId = null;
let busy = false;

function notice(message) {
  $("appNotice").textContent = message;
}

function authView(loggedIn) {
  $("authStatus").textContent = loggedIn ? "ログイン済み" : "未ログイン";
  $("loginButton").hidden = loggedIn;
  $("logoutButton").hidden = !loggedIn;
  $("logoutButton").disabled = !loggedIn;
  $("refreshButton").disabled = !loggedIn;
  $("statusFilter").disabled = !loggedIn;
  for (const id of ["taskTitle", "taskDescription", "taskPriority", "taskDueDate", "taskSubmit"]) {
    $(id).disabled = !loggedIn || busy;
  }
  for (const id of ["cognitoDomain", "clientId", "apiBase"]) {
    $(id).disabled = loggedIn;
  }
  $("cancelEditButton").disabled = !loggedIn || busy;
  $("loginButton").disabled = loggedIn;
  $("refreshButton").disabled = !loggedIn || busy;
}

function base64url(bytes) {
  let value = "";
  for (const byte of bytes) value += String.fromCharCode(byte);
  return btoa(value).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

function randomValue() {
  return base64url(crypto.getRandomValues(new Uint8Array(32)));
}

function secureOrigin(raw, type) {
  const url = new URL(raw.trim());
  const hostname = url.hostname;
  const validDomain = type === "cognito"
    ? hostname.endsWith(".amazoncognito.com")
    : hostname.endsWith(".execute-api.ap-northeast-1.amazonaws.com");

  if (url.protocol !== "https:" || !validDomain || url.username ||
      url.password || url.pathname !== "/" || url.search || url.hash) {
    throw new Error("CognitoドメインとAPI呼び出しURLは、AWSが発行したHTTPSのルートURLを入力してください。");
  }
  return url.origin;
}

function getConfig() {
  const domain = secureOrigin($("cognitoDomain").value, "cognito");
  const apiBase = secureOrigin($("apiBase").value, "api");
  const clientId = $("clientId").value.trim();
  if (!/^[a-zA-Z0-9]+$/.test(clientId)) {
    throw new Error("CognitoのアプリクライアントIDを確認してください。");
  }
  return { domain, apiBase, clientId };
}

function saveConfig(config) {
  sessionStorage.setItem(CONFIG_KEY, JSON.stringify(config));
}

function restoreConfig() {
  try {
    const config = JSON.parse(sessionStorage.getItem(CONFIG_KEY) || "null");
    if (!config) return;
    $("cognitoDomain").value = config.domain || "";
    $("apiBase").value = config.apiBase || "";
    $("clientId").value = config.clientId || "";
  } catch {
    sessionStorage.removeItem(CONFIG_KEY);
  }
}

function redirectUri() {
  // Cognitoの許可済みコールバックURLに、末尾の / を含めて事前登録する。
  if (!ALLOWED_ORIGINS.has(window.location.origin)) {
    throw new Error("ログイン検証には http://localhost:3000/ または指定のCloudFront URLを使用してください。");
  }
  return window.location.origin + "/";
}

async function login() {
  const redirect = redirectUri();
  const config = getConfig();
  saveConfig(config);

  const verifier = randomValue();
  const state = randomValue();
  const digest = await crypto.subtle.digest(
    "SHA-256", new TextEncoder().encode(verifier)
  );
  const challenge = base64url(new Uint8Array(digest));
  sessionStorage.setItem(VERIFIER_KEY, verifier);
  sessionStorage.setItem(STATE_KEY, state);

  const params = new URLSearchParams({
    response_type: "code",
    client_id: config.clientId,
    redirect_uri: redirect,
    scope: "openid email",
    state,
    code_challenge: challenge,
    code_challenge_method: "S256"
  });
  window.location.assign(config.domain + "/oauth2/authorize?" + params);
}

async function finishLogin() {
  const query = new URLSearchParams(window.location.search);
  if (!query.has("code") && !query.has("error")) return;

  // 認可コードをアドレスバーと現在の履歴エントリから速やかに取り除く。
  history.replaceState(null, "", "/");
  if (query.has("error")) {
    sessionStorage.removeItem(STATE_KEY);
    sessionStorage.removeItem(VERIFIER_KEY);
    throw new Error("Cognitoでログインできませんでした: " + query.get("error"));
  }

  const expectedState = sessionStorage.getItem(STATE_KEY);
  const verifier = sessionStorage.getItem(VERIFIER_KEY);
  const receivedState = query.get("state");
  sessionStorage.removeItem(STATE_KEY);
  sessionStorage.removeItem(VERIFIER_KEY);
  if (!expectedState || expectedState !== receivedState || !verifier) {
    throw new Error("認証の照合に失敗しました（state / PKCE）。もう一度ログインしてください。");
  }

  const config = getConfig();
  notice("認可コードを受信しました。Cognitoでアクセストークンを取得しています…");
  const response = await fetch(config.domain + "/oauth2/token", {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "authorization_code",
      client_id: config.clientId,
      code: query.get("code"),
      redirect_uri: redirectUri(),
      code_verifier: verifier
    }),
    cache: "no-store"
  });
  if (!response.ok) {
    throw new Error("トークン交換に失敗しました（HTTP " + response.status + "）。");
  }
  const tokens = await response.json();
  if (typeof tokens.access_token !== "string" || !tokens.access_token) {
    throw new Error("アクセストークンを取得できませんでした。");
  }
  accessToken = tokens.access_token; // 意図的にメモリ内にのみ保存する。
  authView(true);
  $("configPanel").open = false;
  notice("ログイン成功。自分のタスク一覧を取得します。");
  await loadTasks();
}

function emptyMessage(title, message) {
  const container = $("taskList");
  container.replaceChildren();
  const box = document.createElement("div");
  box.className = "empty";
  const heading = document.createElement("strong");
  heading.textContent = title;
  const body = document.createElement("p");
  body.textContent = message;
  box.append(heading, body);
  container.append(box);
}

function renderTasks() {
  const filter = $("statusFilter").value;
  const list = fetchedTasks.filter((task) => filter === "all" || task.status === filter);
  $("taskCount").textContent = "（" + list.length + "件）";
  if (list.length === 0) {
    emptyMessage("表示するタスクはありません", "左側のフォームから新しいタスクを登録できます。");
    return;
  }
  const container = $("taskList");
  container.replaceChildren();
  const wrapper = document.createElement("div");
  wrapper.className = "task-items";
  for (const task of list) {
    const article = document.createElement("article");
    article.className = "task-item";
    const heading = document.createElement("strong");
    heading.textContent = String(task.title || "（タイトルなし）");
    const badge = document.createElement("span");
    badge.className = task.status === "done" ? "task-done" : "task-todo";
    badge.textContent = task.status === "done" ? "完了" : "未完了";
    const top = document.createElement("div");
    top.className = "task-heading";
    top.append(heading, badge);
    article.append(top);
    if (task.description) {
      const description = document.createElement("p");
      description.textContent = String(task.description);
      article.append(description);
    }
    const meta = document.createElement("small");
    const priority = { high: "高", medium: "中", low: "低" }[task.priority] || "中";
    meta.textContent = "優先度: " + priority + (task.dueDate ? " ・ 期限: " + task.dueDate : "");
    article.append(meta);
    const actions = document.createElement("div");
    actions.className = "task-actions";
    actions.append(
      actionButton(task.status === "done" ? "未完了に戻す" : "完了にする", "button-secondary",
        () => toggleStatus(task)),
      actionButton("編集", "button-secondary", () => beginEdit(task)),
      actionButton("削除", "button-danger", () => removeTask(task))
    );
    article.append(actions);
    wrapper.append(article);
  }
  container.append(wrapper);
}


function actionButton(label, cssClass, action) {
  const button = document.createElement("button");
  button.type = "button";
  button.className = cssClass;
  button.textContent = label;
  button.disabled = busy || !accessToken;
  button.addEventListener("click", () => {
    Promise.resolve().then(action).catch((error) => notice("操作エラー: " + error.message));
  });
  return button;
}

function setBusy(value) {
  busy = value;
  authView(Boolean(accessToken));
  // 編集ボタンなども多重クリックできないよう制御する。
  for (const button of $("taskList").querySelectorAll("button")) {
    button.disabled = busy || !accessToken;
  }
}

async function callTaskApi(method, path, body) {
  if (!accessToken) throw new Error("Cognitoでログインしてください。");
  const config = getConfig();
  const response = await fetch(config.apiBase + path, {
    method,
    headers: {
      Authorization: "Bearer " + accessToken,
      ...(body === undefined ? {} : { "Content-Type": "application/json" })
    },
    ...(body === undefined ? {} : { body: JSON.stringify(body) }),
    cache: "no-store"
  });
  if (!response.ok) {
    if (response.status === 401) {
      accessToken = null;
      fetchedTasks = [];
      resetEditor();
      authView(false);
      $("taskCount").textContent = "（0件）";
      emptyMessage("認証が必要です", "再度ログインしてください。");
    }
    throw new Error(method + " " + path + " に失敗しました（HTTP " + response.status + "）。");
  }
  return response;
}

function resetEditor() {
  editingTaskId = null;
  $("taskForm").reset();
  $("newTaskHeading").textContent = "新しいタスク";
  $("taskSubmit").textContent = "タスクを登録";
  $("cancelEditButton").hidden = true;
}

function beginEdit(task) {
  if (!accessToken || busy) return;
  editingTaskId = task.taskId;
  $("taskTitle").value = task.title || "";
  $("taskDescription").value = task.description || "";
  $("taskPriority").value = task.priority || "medium";
  $("taskDueDate").value = task.dueDate || "";
  $("newTaskHeading").textContent = "タスクを編集";
  $("taskSubmit").textContent = "変更を保存";
  $("cancelEditButton").hidden = false;
  $("taskTitle").focus();
  $("taskForm").scrollIntoView({ behavior: "smooth", block: "nearest" });
}

async function saveTask(event) {
  event.preventDefault();
  if (busy) return;
  if (!accessToken) throw new Error("Cognitoでログインしてください。");

  const title = $("taskTitle").value.trim();
  const description = $("taskDescription").value;
  const priority = $("taskPriority").value;
  const dueDate = $("taskDueDate").value;
  if (!title || title.length > 100 || description.length > 1000) {
    throw new Error("タイトルは1〜100文字、説明は1000文字以内で入力してください。");
  }

  const editingTask = editingTaskId
    ? fetchedTasks.find((item) => item.taskId === editingTaskId)
    : null;
  if (editingTaskId && !editingTask) throw new Error("編集対象が見つかりません。一覧を更新してください。");
  // 現在のLambdaはPATCHで期限の削除をサポートしていない。
  if (editingTask && editingTask.dueDate && !dueDate) {
    throw new Error("現在のAPIでは登録済み期限の削除に非対応です。期限を変更するか、元の日付を入力してください。");
  }
  const body = { title, description, priority };
  if (dueDate) body.dueDate = dueDate;

  setBusy(true);
  try {
    if (editingTask) {
      await callTaskApi("PATCH", "/tasks/" + encodeURIComponent(editingTaskId), body);
    } else {
      await callTaskApi("POST", "/tasks", body);
      $("statusFilter").value = "all";
    }
    const message = editingTask ? "タスクを更新しました（HTTP 200）。" : "タスクを登録しました（HTTP 201）。";
    resetEditor();
    await loadTasks();
    notice(message);
  } finally {
    setBusy(false);
  }
}

async function toggleStatus(task) {
  if (busy) return;
  setBusy(true);
  try {
    const nextStatus = task.status === "done" ? "todo" : "done";
    await callTaskApi("PATCH", "/tasks/" + encodeURIComponent(task.taskId), { status: nextStatus });
    await loadTasks();
    notice(nextStatus === "done" ? "タスクを完了にしました（HTTP 200）。" : "タスクを未完了に戻しました（HTTP 200）。");
  } finally {
    setBusy(false);
  }
}

async function removeTask(task) {
  if (busy || !window.confirm("「" + task.title + "」を削除しますか？この操作は元に戻せません。")) return;
  setBusy(true);
  try {
    const response = await callTaskApi("DELETE", "/tasks/" + encodeURIComponent(task.taskId));
    if (response.status !== 204) throw new Error("削除の応答が想定と異なります（HTTP " + response.status + "）。");
    if (editingTaskId === task.taskId) resetEditor();
    await loadTasks();
    notice("タスクを削除しました（HTTP 204）。");
  } finally {
    setBusy(false);
  }
}

async function loadTasks() {
  if (!accessToken) throw new Error("先にログインしてください。");
  const config = getConfig();
  notice("GET /tasks を呼び出し中…");
  const response = await fetch(config.apiBase + "/tasks", {
    method: "GET",
    headers: { Authorization: "Bearer " + accessToken },
    cache: "no-store"
  });
  if (!response.ok) {
    if (response.status === 401) {
      accessToken = null;
      fetchedTasks = [];
      resetEditor();
      authView(false);
      $("taskCount").textContent = "（0件）";
      emptyMessage("認証が必要です", "再度ログインしてください。");
    }
    throw new Error("GET /tasks に失敗しました（HTTP " + response.status + "）。");
  }
  const data = await response.json();
  if (!Array.isArray(data.tasks)) throw new Error("API応答の形式が想定と異なります。");
  fetchedTasks = data.tasks;
  renderTasks();
  notice("ログイン中：GET /tasks が成功しました（HTTP " + response.status + "）。");
}

function logout() {
  accessToken = null;
  fetchedTasks = [];
  resetEditor();
  authView(false);
  $("statusFilter").value = "all";
  $("taskCount").textContent = "（0件）";
  emptyMessage("ログアウトしました", "再度ログインするとタスクを取得できます。");
  const config = getConfig();
  if (window.location.origin === CLOUDFRONT_ORIGIN) {
    // 公開環境ではCognitoセッションも終了させる。
    const params = new URLSearchParams({
      client_id: config.clientId,
      logout_uri: CLOUDFRONT_ORIGIN + "/"
    });
    window.location.assign(config.domain + "/logout?" + params);
    return;
  }
  // 開発環境ではローカルのアクセストークンのみ破棄する。
  // Cognito側のセッション終了はCloudFront環境で検証する。
  notice("ローカルのログイン状態を消去しました。Cognito側のセッションは残る場合があります。");
}

$("loginButton").addEventListener("click", () => {
  login().catch((error) => notice("ログインエラー: " + error.message));
});
$("logoutButton").addEventListener("click", () => {
  try { logout(); } catch (error) { notice("ログアウトエラー: " + error.message); }
});
$("refreshButton").addEventListener("click", () => {
  loadTasks().catch((error) => notice("APIエラー: " + error.message));
});
$("statusFilter").addEventListener("change", renderTasks);
$("taskForm").addEventListener("submit", (event) => {
  saveTask(event).catch((error) => notice("タスク保存エラー: " + error.message));
});
$("cancelEditButton").addEventListener("click", resetEditor);

restoreConfig();
authView(false);
finishLogin().catch((error) => notice("認証・通信エラー: " + error.message));
