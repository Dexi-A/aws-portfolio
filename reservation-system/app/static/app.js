"use strict";
const form = document.getElementById("reservation-form");
const roomEl = document.getElementById("room");
const startEl = document.getElementById("start");
const nameEl = document.getElementById("name");
const messageEl = document.getElementById("message");
const listEl = document.getElementById("reservation-list");
const statusEl = document.getElementById("list-status");
const submitBtn = document.getElementById("submit-btn");
const resetBtn = document.getElementById("reset-btn");
let editingId = null;
let reservations = [];

function message(text, error = false) {
  messageEl.textContent = text;
  messageEl.className = error ? "error" : "success";
}
function resetForm() {
  editingId = null;
  form.reset();
  submitBtn.textContent = "予約を登録";
  resetBtn.hidden = true;
}
async function api(path, options = {}) {
  const response = await fetch(path, {
    ...options,
    headers: {"Content-Type": "application/json", ...options.headers}
  });
  const result = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(result.error || `HTTP ${response.status}`);
  return result;
}
function addCell(row, text) {
  const td = document.createElement("td");
  td.textContent = text;
  row.appendChild(td);
  return td;
}
async function loadReservations() {
  statusEl.textContent = "読み込み中…";
  listEl.replaceChildren();
  try {
    reservations = await api("/reservations");
    if (!reservations.length) {
      statusEl.textContent = "予約はありません。";
      return;
    }
    statusEl.textContent = `${reservations.length}件の予約を表示しています。`;
    for (const item of reservations) {
      const tr = document.createElement("tr");
      if (item.status === "cancelled") tr.className = "cancelled";
      addCell(tr, item.start_at_local.replace("T", " "));
      addCell(tr, `会議室 ${item.room_id}`);
      addCell(tr, item.customer_name); // HTMLとして挿入しない（XSS対策）
      addCell(tr, item.status === "confirmed" ? "予約中" : "キャンセル");
      const td = document.createElement("td");
      if (item.status === "confirmed") {
        const edit = document.createElement("button");
        edit.type = "button";
        edit.textContent = "編集";
        edit.className = "secondary";
        edit.addEventListener("click", () => {
          editingId = item.id;
          roomEl.value = item.room_id;
          startEl.value = item.start_at_local;
          nameEl.value = item.customer_name;
          submitBtn.textContent = "変更を保存";
          resetBtn.hidden = false;
          form.scrollIntoView({behavior: "smooth"});
        });
        const cancel = document.createElement("button");
        cancel.type = "button";
        cancel.textContent = "取消";
        cancel.addEventListener("click", async () => {
          if (!confirm("この予約をキャンセルしますか？")) return;
          try {
            await api(`/reservations/${item.id}/cancel`, {method: "POST"});
            if (editingId === item.id) resetForm();
            message("予約をキャンセルしました。");
            await loadReservations();
          } catch (err) { message(err.message, true); }
        });
        td.append(edit, cancel);
      }
      tr.appendChild(td);
      listEl.appendChild(tr);
    }
  } catch (err) {
    statusEl.textContent = "予約一覧の取得に失敗しました。RDS作成前はDB未接続のため想定どおりです。";
    message(err.message, true);
  }
}
form.addEventListener("submit", async (event) => {
  event.preventDefault();
  if (!startEl.value.endsWith(":00")) {
    message("予約開始時刻は毎時00分を指定してください。", true);
    return;
  }
  const payload = {
    room_id: roomEl.value,
    start_at_local: startEl.value,
    customer_name: nameEl.value
  };
  const isEdit = editingId !== null;
  const path = isEdit ? `/reservations/${editingId}` : "/reservations";
  submitBtn.disabled = true;
  try {
    await api(path, {method: isEdit ? "PATCH" : "POST", body: JSON.stringify(payload)});
    resetForm();
    message(isEdit ? "予約を変更しました。" : "予約を登録しました。");
    await loadReservations();
  } catch (err) {
    message(err.message, true);
  } finally {
    submitBtn.disabled = false;
  }
});
resetBtn.addEventListener("click", resetForm);
document.getElementById("refresh-btn").addEventListener("click", loadReservations);
loadReservations();
