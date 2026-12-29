/* 骨架屏清理：骨架所在的父容器一旦新增了真实节点（数据到了），立刻摘掉 [data-sk]。
   不按初始子节点判断（同容器里可能本来就有静态块），只看后续新增。
   兜底：6 秒仍没数据也摘掉，让页面露出真实空态/错误态，不假装一直在加载。 */
(function () {
  var sks = document.querySelectorAll('[data-sk]');
  for (var i = 0; i < sks.length; i++) {
    (function (sk) {
      var p = sk.parentNode;
      if (!p) return;
      var done = false;
      function drop() {
        if (done) return;
        done = true;
        if (sk.parentNode) sk.parentNode.removeChild(sk);
        if (mo) mo.disconnect();
      }
      var mo = null;
      if (window.MutationObserver) {
        mo = new MutationObserver(function (muts) {
          for (var m = 0; m < muts.length; m++) {
            var added = muts[m].addedNodes;
            for (var a = 0; a < added.length; a++) {
              if (added[a] !== sk && added[a].nodeType === 1) { drop(); return; }
            }
          }
        });
        mo.observe(p, { childList: true });
      }
      setTimeout(drop, 6000);
    })(sks[i]);
  }
})();
