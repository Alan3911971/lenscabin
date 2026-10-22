
var editingId = null;

function getPhone() {
  try {
    var u = JSON.parse(localStorage.getItem("lenscabin_user") || "null");
    return u ? (u.mobile || "") : "";
  } catch(e) { return ""; }
}

async function loadAddresses() {
  var p = getPhone();
  if (!p) { document.getElementById("addrList").innerHTML = "<div class=\"empty-state\"><div class=\"icon\">🔒</div><p>请先登录</p><button class=\"add-btn\" onclick=\"location.href=\'/login.html\'\">去登录</button></div>"; return; }
  try {
    var r = await fetch("/api/v1/public/addresses?phone=" + encodeURIComponent(p));
    var d = await r.json();
    var items = d.data || [];
    var html = "";
    if (!items.length) {
      html = "<div class=\"empty-state\"><div class=\"icon\">📍</div><p>暂无收货地址</p></div>";
    } else {
      items.forEach(function(a) {
        html += "<div class=\"addr-card" + (a.is_default ? " default" : "") + "\"><div class=\"receiver\">" + a.receiver + "<span>" + a.phone + "</span>" + (a.is_default ? "<span class=\"badge\">默认</span>" : "") + "</div><div class=\"detail\">" + a.addr + (a.detail ? " " + a.detail : "") + "</div><div class=\"actions\"><button onclick=\"editAddr(" + a.id + ")\">编辑</button><button onclick=\"setDefault(" + a.id + ")\">" + (a.is_default ? "取消默认" : "设为默认") + "</button><button class=\"del\" onclick=\"deleteAddr(" + a.id + ")\">删除</button></div></div>";
      });
    }
    document.getElementById("addrList").innerHTML = html;
  } catch(e) {
    document.getElementById("addrList").innerHTML = "<div class=\"empty-state\"><p>加载失败</p></div>";
  }
}

function showForm(data) {
  editingId = data ? data.id : null;
  document.getElementById("formTitle").textContent = editingId ? "编辑地址" : "新增地址";
  document.getElementById("fReceiver").value = data ? (data.receiver || "") : "";
  document.getElementById("fPhone").value = data ? (data.phone || "") : "";
  document.getElementById("fAddr").value = data ? (data.addr || "") : "";
  document.getElementById("fDetail").value = data ? (data.detail || "") : "";
  document.getElementById("fDefault").checked = data ? !!data.is_default : false;
  document.getElementById("formOverlay").classList.add("show");
}

function hideForm() {
  document.getElementById("formOverlay").classList.remove("show");
}

async function saveAddress() {
  var p = getPhone();
  if (!p) { alert("请先登录"); return; }
  var receiver = document.getElementById("fReceiver").value.trim();
  var phone = document.getElementById("fPhone").value.trim();
  var addr = document.getElementById("fAddr").value.trim();
  var detail = document.getElementById("fDetail").value.trim();
  var is_default = document.getElementById("fDefault").checked;
  if (!receiver || !phone || !addr) { alert("请填写完整信息"); return; }
  
  var url = "/api/v1/public/addresses";
  var method = "POST";
  var body = { phone: p, address: { receiver: receiver, phone: phone, addr: addr, detail: detail, is_default: is_default } };
  
  if (editingId) {
    url += "/" + editingId;
    method = "PUT";
  }
  
  try {
    var r = await fetch(url, { method: method, headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });
    var d = await r.json();
    if (d.code === 0) {
      hideForm();
      
var m=document.getElementById("menuBtn"),cb=document.getElementById("closeBtn"),d=document.getElementById("drawer"),o=document.getElementById("overlay");
function openMenu(){d.classList.add("open");o.classList.add("open");document.body.style.overflow="hidden"}
function closeMenu(){d.classList.remove("open");o.classList.remove("open");document.body.style.overflow=""}
m&&m.addEventListener("click",openMenu);cb&&cb.addEventListener("click",closeMenu);o&&o.addEventListener("click",closeMenu);
loadAddresses();
    } else {
      alert("保存失败: " + (d.message || ""));
    }
  } catch(e) {
    alert("网络错误");
  }
}

async function deleteAddr(id) {
  if (!confirm("确定删除此地址？")) return;
  var p = getPhone();
  if (!p) return;
  try {
    var r = await fetch("/api/v1/public/addresses/" + id + "?phone=" + encodeURIComponent(p), { method: "DELETE" });
    var d = await r.json();
    if (d.code === 0) 
var m=document.getElementById("menuBtn"),cb=document.getElementById("closeBtn"),d=document.getElementById("drawer"),o=document.getElementById("overlay");
function openMenu(){d.classList.add("open");o.classList.add("open");document.body.style.overflow="hidden"}
function closeMenu(){d.classList.remove("open");o.classList.remove("open");document.body.style.overflow=""}
m&&m.addEventListener("click",openMenu);cb&&cb.addEventListener("click",closeMenu);o&&o.addEventListener("click",closeMenu);
loadAddresses();
  } catch(e) {}
}

async function setDefault(id) {
  var p = getPhone();
  if (!p) return;
  try {
    var r = await fetch("/api/v1/public/addresses/" + id, { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ phone: p, address: { is_default: true } }) });
    var d = await r.json();
    if (d.code === 0) 
var m=document.getElementById("menuBtn"),cb=document.getElementById("closeBtn"),d=document.getElementById("drawer"),o=document.getElementById("overlay");
function openMenu(){d.classList.add("open");o.classList.add("open");document.body.style.overflow="hidden"}
function closeMenu(){d.classList.remove("open");o.classList.remove("open");document.body.style.overflow=""}
m&&m.addEventListener("click",openMenu);cb&&cb.addEventListener("click",closeMenu);o&&o.addEventListener("click",closeMenu);
loadAddresses();
  } catch(e) {}
}

async function editAddr(id) {
  var p = getPhone();
  if (!p) return;
  try {
    var r = await fetch("/api/v1/public/addresses?phone=" + encodeURIComponent(p));
    var d = await r.json();
    var items = d.data || [];
    var item = items.find(function(a) { return a.id === id; });
    if (item) showForm(item);
  } catch(e) {}
}


var m=document.getElementById("menuBtn"),cb=document.getElementById("closeBtn"),d=document.getElementById("drawer"),o=document.getElementById("overlay");
function openMenu(){d.classList.add("open");o.classList.add("open");document.body.style.overflow="hidden"}
function closeMenu(){d.classList.remove("open");o.classList.remove("open");document.body.style.overflow=""}
m&&m.addEventListener("click",openMenu);cb&&cb.addEventListener("click",closeMenu);o&&o.addEventListener("click",closeMenu);
loadAddresses();
