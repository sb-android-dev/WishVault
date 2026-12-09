// Tier 2 extractor script, run in an off-screen WebView after the product page has rendered
// (see WebViewPageExtractor). Returns a JSON string: {url, title, image, price, blocked, unavailable, settled}.
// `price` is display text such as "₹1,899"; Kotlin parses it. Keep this free of ES2015+ features
// that very old WebViews lack.
(function () {
  function text(el) { return el ? (el.textContent || '').replace(/\s+/g, ' ').trim() : ''; }
  function q(sel) { return document.querySelector(sel); }

  var PRICE = /^(₹|Rs\.?|INR|US\$|\$|€|£)\d[\d,]*(\.\d{1,2})?$/i;
  var MIN_MAIN_PRICE_PX = 16; // CSS px; product pages show the price to pay large (Flipkart: 22px)
  function compact(s) { return (s || '').replace(/[\s ]+/g, ''); }

  function struckThrough(el) {
    for (var n = el, i = 0; n && n.nodeType === 1 && i < 5; n = n.parentElement, i++) {
      var deco = getComputedStyle(n).textDecorationLine || getComputedStyle(n).textDecoration || '';
      if (deco.indexOf('line-through') >= 0 || n.tagName === 'DEL' || n.tagName === 'S') return true;
    }
    var kids = el.querySelectorAll('*');
    for (var k = 0; k < kids.length; k++) {
      if ((getComputedStyle(kids[k]).textDecorationLine || '').indexOf('line-through') >= 0) return true;
    }
    return false;
  }

  function fontSize(el) {
    var size = parseFloat(getComputedStyle(el).fontSize) || 0;
    var kids = el.querySelectorAll('*');
    for (var k = 0; k < kids.length; k++) size = Math.max(size, parseFloat(getComputedStyle(kids[k]).fontSize) || 0);
    return size;
  }

  // The price a shopper sees first: the largest visible, not struck-through price near the top of
  // the page. Works without knowing the shop's (often obfuscated) class names.
  function prominentPrice() {
    var best = '', bestSize = 0;
    var all = document.body ? document.body.getElementsByTagName('*') : [];
    for (var i = 0; i < all.length; i++) {
      var el = all[i];
      if (el.childElementCount > 4 || /^(SCRIPT|STYLE|NOSCRIPT|OPTION)$/.test(el.tagName)) continue;
      var t = compact(el.textContent);
      if (t.length > 20 || !PRICE.test(t)) continue;
      var deeper = false;
      for (var c = 0; c < el.children.length; c++) {
        if (PRICE.test(compact(el.children[c].textContent))) { deeper = true; break; }
      }
      if (deeper) continue; // prefer the innermost element holding the whole price
      var r = el.getBoundingClientRect();
      if (r.width < 1 || r.height < 1 || r.right < 0 || r.left > window.innerWidth) continue;
      if (r.top + window.scrollY > 1400) continue;
      if (getComputedStyle(el).visibility === 'hidden' || struckThrough(el)) continue;
      // Small prices are "similar items" strips, offers or per-unit prices, which often render
      // before the main price; ignoring them makes the caller poll again instead.
      var size = fontSize(el);
      if (size >= MIN_MAIN_PRICE_PX && size > bestSize) { best = t; bestSize = size; }
    }
    return best;
  }

  var host = location.hostname.replace(/^(www|m|smile)\./, '');
  var out = { url: location.href, title: '', image: '', price: '', blocked: false, unavailable: false, settled: false };
  // The shop's own price block was looked for: no price there means none, not "guess one".
  var ownPriceOnly = false;

  // A store's own "can't buy this now" line, matched by its exact text (class names change).
  function hasOwnText(re) {
    var all = document.body ? document.body.getElementsByTagName('*') : [];
    for (var i = 0; i < all.length; i++) {
      var el = all[i];
      if (el.childElementCount > 0 || /^(SCRIPT|STYLE|NOSCRIPT)$/.test(el.tagName)) continue;
      if (re.test(text(el))) return true;
    }
    return false;
  }

  if (/^amazon\./.test(host)) {
    // Without a featured offer ("See all buying options") Amazon has no price to pay, and the
    // largest price on the page is a sponsored product's: never fall back to it.
    ownPriceOnly = true;
    out.blocked = !!q('form[action*="validateCaptcha"], form[action*="Captcha"], #captchacharacters');
    out.title = text(q('#productTitle, #title'));
    var core = q('#corePriceDisplay_mobile_feature_div, #corePriceDisplay_desktop_feature_div, #corePrice_mobile_feature_div, ' +
      '#corePrice_feature_div, #apex_mobile, #apex_desktop');
    var toPay = (core || document).querySelector('.priceToPay, .apexPriceToPay');
    if (toPay) {
      out.price = compact(text(toPay.querySelector('.a-offscreen')));
      if (!out.price) {
        var whole = text(toPay.querySelector('.a-price-whole')).replace(/[^\d,]/g, '');
        var fraction = text(toPay.querySelector('.a-price-fraction')).replace(/\D/g, '');
        if (whole) out.price = text(toPay.querySelector('.a-price-symbol')) + whole + (fraction ? '.' + fraction : '');
      }
    }
    // The buy box has rendered: whatever price it has (maybe none) is final, no need to wait more.
    out.settled = !!out.title && !!q('#buybox, #buyBoxAccordion, #unqualifiedBuyBox, #outOfStock');
    var stock = text(q('#availability')).toLowerCase();
    out.unavailable = !!q('#outOfStock') || stock.indexOf('currently unavailable') >= 0 || stock.indexOf('out of stock') >= 0;
    var img = q('#landingImage, #imgBlkFront, img#main-image, img[id^="main-image"]');
    if (img) out.image = img.getAttribute('data-old-hires') || img.getAttribute('data-a-hires') || img.src || '';
  } else if (/(^|\.)flipkart\.com$/.test(host)) {
    out.title = text(q('h1'));
    out.unavailable = hasOwnText(/^(Sold Out|Currently Unavailable|Coming Soon)!?$/i);
  }

  if (out.unavailable) out.price = '';
  else if (!out.blocked && !PRICE.test(out.price)) out.price = ownPriceOnly ? '' : prominentPrice();
  if (!/^https?:/.test(out.image)) out.image = '';
  return JSON.stringify(out);
})();
