// Cart cloud sync helper for LensCabin
function getCartPhone() {
  try {
    var u = JSON.parse(localStorage.getItem("lenscabin_user") || "null");
    return u ? (u.mobile || u.phone || "") : "";
  } catch (e) { return ""; }
}

function syncCartWithServer() {
  var p = getCartPhone();
  if (!p) return;
  var items = JSON.parse(localStorage.getItem("lenscabin_cart") || "[]");
  fetch("/api/v1/public/cart/sync", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ phone: p, items: items })
  }).catch(function() {});
}

function loadServerCart() {
  var p = getCartPhone();
  if (!p) return;
  fetch("/api/v1/public/cart/merge", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      phone: p,
      items: JSON.parse(localStorage.getItem("lenscabin_cart") || "[]")
    })
  }).then(function(r) { return r.json(); })
  .then(function(d) {
    if (d.code === 0 && d.data && d.data.length) {
      localStorage.setItem("lenscabin_cart", JSON.stringify(d.data));
    }
    var b = document.getElementById("cartBadge");
    if (b) {
      var cart = JSON.parse(localStorage.getItem("lenscabin_cart") || "[]");
      b.textContent = cart.reduce(function(s, i) { return s + (i.qty || 1); }, 0);
    }
  }).catch(function() {});
}

// Favorites / Wishlist
function getFavPhone() {
  try {
    var u = JSON.parse(localStorage.getItem("lenscabin_user") || "null");
    return u ? (u.mobile || "") : "";
  } catch(e) { return ""; }
}

function toggleFav(id, name, price, img, material, shape) {
  var p = getFavPhone();
  if (!p) { return; }
  fetch("/api/v1/public/favorites/toggle", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      phone: p,
      item: { id: id, name: name, price: price, main_image: img, material: material, shape: shape }
    })
  }).then(function(r) { return r.json(); })
  .then(function(d) {
    var btns = document.querySelectorAll(".fav-btn");
    for (var i = 0; i < btns.length; i++) {
      if (btns[i].dataset.pid == id) {
        btns[i].classList.toggle("faved", d.favorited);
      }
    }
  }).catch(function() {});
}

function loadFavStatus() {
  var p = getFavPhone();
  if (!p) return;
  fetch("/api/v1/public/favorites?phone=" + encodeURIComponent(p))
  .then(function(r) { return r.json(); })
  .then(function(d) {
    if (!d.data || !d.data.length) return;
    var favIds = {};
    d.data.forEach(function(f) { favIds[f.id] = true; });
    var btns = document.querySelectorAll(".fav-btn");
    for (var i = 0; i < btns.length; i++) {
      if (favIds[parseInt(btns[i].dataset.pid)]) {
        btns[i].classList.add("faved");
      }
    }
  }).catch(function() {});
}

// Auto-inject fav buttons on product cards
function injectFavButtons() {
  var cards = document.querySelectorAll(".product-card:not([data-fav-processed])");
  for (var i = 0; i < cards.length; i++) {
    var card = cards[i];
    card.setAttribute("data-fav-processed", "1");
    var pid = parseInt(card.getAttribute("data-pid"));
    if (!pid) {
      // Try to extract from onclick
      var onclick = card.getAttribute("onclick") || "";
      var m = onclick.match(/id=(\d+)/);
      if (m) pid = parseInt(m[1]);
      card.setAttribute("data-pid", pid || "");
    }
    if (!pid || card.querySelector(".fav-btn")) continue;
    var btn = document.createElement("button");
    btn.className = "fav-btn";
    btn.dataset.pid = pid;
    btn.innerHTML = '<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M20.84 4.61a5.5 5.5 0 0 0-7.78 0L12 5.67l-1.06-1.06a5.5 5.5 0 0 0-7.78 7.78l1.06 1.06L12 21.23l7.78-7.78 1.06-1.06a5.5 5.5 0 0 0 0-7.78z"/></svg>';
    btn.title = "收藏";
    btn.onclick = function(e) {
      e.stopPropagation();
      var card2 = this.closest(".product-card");
      var nm = card2 ? card2.querySelector(".product-name") : null;
      toggleFav(parseInt(this.dataset.pid), nm ? (nm.textContent || "") : "", 0);
    };
    card.appendChild(btn);
  }
}

// Watch for DOM changes
var _favObserver = new MutationObserver(function() { injectFavButtons(); });
_favObserver.observe(document.body, { childList: true, subtree: true });
setTimeout(injectFavButtons, 200);
