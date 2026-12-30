(function() {
    if (window.__clintBottomNavDetected !== undefined) return;
    window.__clintBottomNavDetected = false;

    function check() {
        if (window.__clintBottomNavDetected) return;
        var vh = window.innerHeight;
        var vw = window.innerWidth;
        var minTop = vh * 0.55;
        var maxHeight = vh * 0.25;
        var minWidth = vw * 0.45;
        // Pasek ma co najmniej 45% szerokości, więc leży pod jedną z trzech pionowych linii. Wystarczy sprawdzić elementy pod nimi.
        var seen = new Set();
        for (var y = vh - 2; y >= minTop; y -= 16) {
            for (var c = 1; c <= 3; c++) {
                var stack = document.elementsFromPoint(vw * c / 4, y);
                for (var i = 0; i < stack.length; i++) {
                    for (var el = stack[i]; el && !seen.has(el); el = el.parentElement) {
                        seen.add(el);
                        if (isBottomNav(el)) {
                            window.__clintBottomNavDetected = true;
                            BottomNavBridge.onBottomNavDetected(true);
                            return;
                        }
                    }
                }
            }
        }

        function isBottomNav(el) {
            if (!el.offsetParent && el.tagName !== 'BODY' && el.tagName !== 'HTML') return false;
            var s = window.getComputedStyle(el);
            if (s.position !== 'fixed' && s.position !== 'sticky') return false;
            if (s.display === 'none' || s.visibility === 'hidden') return false;
            var r = el.getBoundingClientRect();
            return r.width >= minWidth && r.height > 0 && r.height <= maxHeight && r.top >= minTop;
        }
    }

    var debounceTimer = null;
    function debounceCheck() {
        clearTimeout(debounceTimer);
        debounceTimer = setTimeout(check, 300);
    }

    setTimeout(check, 600);
    setTimeout(check, 2000);

    var observer = new MutationObserver(function() {
        if (!window.__clintBottomNavDetected) debounceCheck();
    });

    function startObserver() {
        var target = document.body || document.documentElement;
        if (!target) return;
        observer.observe(target, { childList: true, subtree: true });
        setTimeout(function() { observer.disconnect(); }, 10000);
    }

    if (document.body) {
        startObserver();
    } else {
        document.addEventListener('DOMContentLoaded', startObserver);
    }
})();
