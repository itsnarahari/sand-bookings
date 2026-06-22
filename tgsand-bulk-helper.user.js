// ==UserScript==
// @name         TGSand Bulk Transfer Autofill Helper
// @namespace    https://sand.telangana.gov.in/
// @version      1.1.5
// @description  Autofill helper for TGSand bulk login (OCR captcha) and transfer payment pages. Scrolls to bottom on order selection.
// @match        https://sand.telangana.gov.in/TGSandBulkWorks/Masters/BlkLogin*
// @match        https://sand.telangana.gov.in/TGSandBulkWorks/Application/BlkTransferPayment*
// @match        https://sand.telangana.gov.in/TGSandBulkWorks/*
// @require      https://cdn.jsdelivr.net/npm/tesseract.js@5/dist/tesseract.min.js
// @grant        none
// @run-at       document-idle
// ==/UserScript==

(function () {
  "use strict";

  const CONFIG = {
    username: "BI003249BH",
    password: "Mohan@143",
    orderId: "PIBLK137580",
    districtValue: "24",
    districtText: "BHADRADRI KOTHAGUDEM",
    stockyardValue: "SY1284",
    stockyardText: "Vijayanagaram De-Siltation(2025)",
    paymentMode: "PAYU",
    paymentUrl: "https://sand.telangana.gov.in/TGSandBulkWorks/Application/BlkTransferPayment",
    autoFillLoginOnLoad: true,
    autoCaptcha: true,
    maxCaptchaRetries: 30,
    captchaMinLength: 3,
    captchaMaxLength: 5,
    tesseractCdn: "https://cdn.jsdelivr.net/npm/tesseract.js@5/dist/tesseract.min.js",
    autoOpenPaymentAfterManualLogin: true,
    autoSelectOrderOnPaymentPage: true,
    autoFillTransferOnLoad: true,

    scanIntervalMs: 500,
    postLoginWatchMs: 15000
  };

  const state = {
    orderLink: null,
    loginFlowRunning: false,
    captchaAttempts: 0,
    tesseractWorker: null,
    tesseractLoadPromise: null,
    alertHandlerInstalled: false,
    onWrongCaptchaAlert: null
  };

  const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
  const $ = (selector, root = document) => root.querySelector(selector);
  const $$ = (selector, root = document) => Array.from(root.querySelectorAll(selector));

  function dispatchInput(el) {
    if (!el) return;
    el.dispatchEvent(new Event("input", { bubbles: true }));
    el.dispatchEvent(new Event("change", { bubbles: true }));
  }

  function setNativeValue(el, value) {
    if (!el) return false;
    const proto = Object.getPrototypeOf(el);
    const descriptor = Object.getOwnPropertyDescriptor(proto, "value");
    if (descriptor && descriptor.set) {
      descriptor.set.call(el, value);
    } else {
      el.value = value;
    }
    dispatchInput(el);
    return true;
  }

  function setRawValue(el, value) {
    if (!el) return false;
    el.value = value;
    el.setAttribute("value", value);
    return true;
  }

  function setStatus(message) {
    console.log("[TGSand helper]", message);
  }

  function findByCandidates(candidates) {
    for (const selector of candidates) {
      const el = $(selector);
      if (el) return el;
    }
    return null;
  }

  function findLoginInput(kind) {
    if (kind === "user") {
      return findByCandidates([
        "#ccMain_txtuser",
        "#ccMain_txtUser",
        "input[name='ctl00$ccMain$txtuser']",
        "input[name='ctl00$ccMain$txtUser']",
        "input[type='text'][id*='user' i]",
        "input[type='text'][name*='user' i]"
      ]);
    }
    return findByCandidates([
      "#ccMain_txtpwd",
      "input[name='ctl00$ccMain$txtpwd']",
      "#ccMain_txtpassword",
      "#ccMain_txtPassword",
      "#ccMain_txtPwd",
      "input[name='ctl00$ccMain$txtpassword']",
      "input[name='ctl00$ccMain$txtPassword']",
      "input[type='password']"
    ]);
  }

  function findCaptchaInput() {
    return findByCandidates([
      "#ccMain_txtEnterCode",
      "input[name='ctl00$ccMain$txtEnterCode']",
      "#ccMain_txtCaptcha",
      "#ccMain_txtCpatcha",
      "input[id*='entercode' i]",
      "input[id*='captcha' i]",
      "input[name*='captcha' i]",
      "input[placeholder*='captcha' i]"
    ]);
  }

  function findCaptchaImageNearInput() {
    const input = findCaptchaInput();
    if (!input) return null;
    let node = input.parentElement;
    for (let depth = 0; depth < 4 && node; depth += 1) {
      const imgs = $$("img", node).filter((img) => img.offsetWidth >= 40 && img.offsetHeight >= 20);
      if (imgs.length) return imgs[0];
      node = node.parentElement;
    }
    return null;
  }

  function findCaptchaImage() {
    return findByCandidates([
      "#ccMain_imgCaptcha",
      "#ccMain_imgCapcha",
      "img[id*='captcha' i]",
      "img[src*='Captcha' i]",
      "img[src*='captcha' i]"
    ]) || findCaptchaImageNearInput();
  }

  function findCaptchaRefreshButton() {
    return findByCandidates([
      "#ccMain_lnkRefresh",
      "a[name='ctl00$ccMain$lnkRefresh']",
      "#ccMain_btnRefresh",
      "a[id*='refresh' i]",
      "img[id*='refresh' i]",
      "a[onclick*='lnkRefresh' i]",
      "a[onclick*='Captcha' i]",
      "img[onclick*='Captcha' i]"
    ]);
  }

  function findLoginButton() {
    return findByCandidates([
      "#ccMain_btnLogin",
      "input[name='ctl00$ccMain$btnLogin']",
      "#ccMain_btnsubmit",
      "#ccMain_btnSubmit",
      "input[name*='btnLogin' i]",
      "input[name*='btnsubmit' i]",
      "input[name*='btnSubmit' i]"
    ]) || $$("button, input[type='button'], input[type='submit'], a").find((el) => {
      const label = `${el.value || ""} ${el.textContent || ""}`.trim();
      return /login here|^login$/i.test(label);
    });
  }

  async function loadTesseractLib() {
    if (typeof Tesseract !== "undefined") return Tesseract;
    if (state.tesseractLoadPromise) return state.tesseractLoadPromise;

    state.tesseractLoadPromise = fetch(CONFIG.tesseractCdn)
      .then((response) => {
        if (!response.ok) throw new Error(`Failed to load Tesseract (${response.status})`);
        return response.text();
      })
      .then((code) => {
        eval(code);
        if (typeof Tesseract === "undefined") {
          throw new Error("Tesseract did not initialize");
        }
        return Tesseract;
      });

    return state.tesseractLoadPromise;
  }

  async function getTesseractWorker() {
    if (state.tesseractWorker) return state.tesseractWorker;
    const TesseractLib = await loadTesseractLib();
    const worker = await TesseractLib.createWorker("eng");
    await worker.setParameters({
      tessedit_char_whitelist: "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz",
      tessedit_pageseg_mode: "7"
    });
    state.tesseractWorker = worker;
    return worker;
  }

  function preprocessCaptchaCanvas(img) {
    const scale = 2;
    const canvas = document.createElement("canvas");
    const width = Math.max(img.naturalWidth || img.width || 120, 80);
    const height = Math.max(img.naturalHeight || img.height || 40, 30);
    canvas.width = width * scale;
    canvas.height = height * scale;
    const ctx = canvas.getContext("2d");
    ctx.imageSmoothingEnabled = false;
    ctx.drawImage(img, 0, 0, canvas.width, canvas.height);

    const imageData = ctx.getImageData(0, 0, canvas.width, canvas.height);
    const { data } = imageData;
    for (let i = 0; i < data.length; i += 4) {
      const gray = data[i] * 0.299 + data[i + 1] * 0.587 + data[i + 2] * 0.114;
      const binary = gray < 145 ? 0 : 255;
      data[i] = binary;
      data[i + 1] = binary;
      data[i + 2] = binary;
    }
    ctx.putImageData(imageData, 0, 0);
    return canvas;
  }

  function scoreCaptchaSubstring(text) {
    let score = text.length * 10;
    if (/[0-9]/.test(text) && /[A-Z]/.test(text)) score += 5;
    if (/^[A-Z0-9]+$/.test(text)) score += 3;
    if (/^(.)\1+$/.test(text)) score -= 25;
    return score;
  }

  function pickBestCaptchaSubstring(text) {
    const min = CONFIG.captchaMinLength;
    const max = CONFIG.captchaMaxLength;
    let best = null;
    let bestScore = -Infinity;

    for (let len = max; len >= min; len -= 1) {
      for (let i = 0; i <= text.length - len; i += 1) {
        const sub = text.slice(i, i + len);
        if (!/^[A-Z0-9]+$/.test(sub)) continue;
        const score = scoreCaptchaSubstring(sub);
        if (score > bestScore) {
          bestScore = score;
          best = sub;
        }
      }
    }

    return best;
  }

  function normalizeCaptchaText(raw) {
    const compact = String(raw || "")
      .replace(/\s+/g, "")
      .replace(/[^A-Za-z0-9]/g, "")
      .toUpperCase();

    if (!compact) return null;
    if (compact.length >= CONFIG.captchaMinLength && compact.length <= CONFIG.captchaMaxLength) {
      return compact;
    }
    if (compact.length < CONFIG.captchaMinLength) {
      return null;
    }
    return pickBestCaptchaSubstring(compact);
  }

  async function recognizeCaptcha(img) {
    if (!img) return null;
    if (!img.complete || !img.naturalWidth) {
      await new Promise((resolve) => {
        img.addEventListener("load", resolve, { once: true });
        img.addEventListener("error", resolve, { once: true });
      });
    }

    const canvas = preprocessCaptchaCanvas(img);
    const worker = await getTesseractWorker();
    const { data } = await worker.recognize(canvas);
    const candidate = normalizeCaptchaText(data.text);
    setStatus(`OCR raw="${(data.text || "").trim()}" -> candidate="${candidate || "invalid"}"`);
    return candidate;
  }

  async function waitForCaptchaImage(maxWaitMs = 8000) {
    const started = Date.now();
    while (Date.now() - started < maxWaitMs) {
      const img = findCaptchaImage();
      if (img && img.src) return img;
      await sleep(250);
    }
    return null;
  }

  function installCaptchaAlertHandler() {
    if (state.alertHandlerInstalled) return;
    state.alertHandlerInstalled = true;
    const originalAlert = window.alert.bind(window);
    window.alert = function (message) {
      const msg = String(message || "");
      if (/please enter correct captcha|enter correct captcha|correct captcha/i.test(msg)) {
        setStatus(`Wrong captcha alert suppressed: ${msg}`);
        if (typeof state.onWrongCaptchaAlert === "function") {
          state.onWrongCaptchaAlert();
        }
        return;
      }
      return originalAlert(message);
    };
  }

  function ensurePasswordFilled() {
    const passwordInput = findLoginInput("password");
    if (!passwordInput) return false;
    setRawValue(passwordInput, CONFIG.password);
    passwordInput.dispatchEvent(new Event("blur", { bubbles: true }));
    return true;
  }

  function refreshCaptcha() {
    if (typeof window.__doPostBack === "function") {
      try {
        window.__doPostBack("ctl00$ccMain$lnkRefresh", "");
        setStatus("Captcha refresh via __doPostBack.");
        return true;
      } catch (err) {
        setStatus(`Captcha __doPostBack refresh failed: ${err.message || err}`);
      }
    }

    const refresh = findCaptchaRefreshButton();
    if (refresh) {
      refresh.click();
      setStatus("Captcha refresh clicked.");
      return true;
    }
    setStatus("Captcha refresh control not found.");
    return false;
  }

  function submitLoginForm() {
    ensurePasswordFilled();

    const btn = document.getElementById("ccMain_btnLogin") || findLoginButton();
    if (!btn) {
      setStatus("Login button not found.");
      return false;
    }

    if (typeof window.__doPostBack === "function") {
      try {
        window.__doPostBack("ctl00$ccMain$btnLogin", "");
        setStatus("Login submitted via __doPostBack.");
        return true;
      } catch (err) {
        setStatus(`Login __doPostBack failed: ${err.message || err}`);
      }
    }

    try {
      btn.click();
      setStatus("Login submitted via button click.");
      return true;
    } catch (err) {
      setStatus(`Login button click failed: ${err.message || err}`);
    }

    const form = btn.form || document.querySelector("form");
    if (form) {
      if (typeof form.requestSubmit === "function") {
        form.requestSubmit(btn);
      } else {
        form.dispatchEvent(new Event("submit", { bubbles: true, cancelable: true }));
      }
      setStatus("Login submitted via form.");
      return true;
    }

    return false;
  }

  function visibleElement(el) {
    if (!el) return false;
    const style = window.getComputedStyle(el);
    if (style.display === "none" || style.visibility === "hidden" || style.opacity === "0") return false;
    const rect = el.getBoundingClientRect();
    return rect.width > 0 && rect.height > 0;
  }

  function findVisibleDialogs() {
    const selectors = [
      'div[role="dialog"]',
      ".modal.show",
      ".modal.in",
      ".modal[style*='display: block' i]",
      ".modal-content",
      ".swal2-container",
      ".ui-dialog"
    ];
    const seen = new Set();
    const dialogs = [];
    for (const selector of selectors) {
      for (const el of $$(selector)) {
        if (seen.has(el) || !visibleElement(el)) continue;
        seen.add(el);
        dialogs.push(el);
      }
    }
    return dialogs;
  }

  function dismissDialog(dialog) {
    const closeCandidates = $$(
      "button, input[type='button'], input[type='submit'], a, .close, [data-dismiss='modal'], [aria-label='Close']",
      dialog
    );
    const closeBtn = closeCandidates.find((btn) => {
      const label = `${btn.value || ""} ${btn.textContent || ""} ${btn.className || ""}`.trim();
      return /ok|close|dismiss|×|cancel|yes/i.test(label) || btn.classList.contains("close");
    }) || closeCandidates[0];

    if (closeBtn) {
      closeBtn.click();
      return true;
    }
    return false;
  }

  function dismissVisibleModals() {
    const dialogs = findVisibleDialogs();
    if (!dialogs.length) return false;
    let dismissed = false;
    for (const dialog of dialogs) {
      dismissed = dismissDialog(dialog) || dismissed;
    }
    return dismissed;
  }

  function findWrongCaptchaPopup() {
    for (const dialog of findVisibleDialogs()) {
      const text = (dialog.innerText || "").toLowerCase();
      if (/correct captcha|invalid captcha|wrong captcha|captcha.*incorrect/.test(text)) {
        return dialog;
      }
    }
    return null;
  }

  async function redirectToPaymentPage() {
    if (!CONFIG.autoOpenPaymentAfterManualLogin) return;
    sessionStorage.setItem("tgsh-login-flow-started", "yes");
    setStatus(`Navigating to ${CONFIG.paymentUrl}`);
    window.location.assign(CONFIG.paymentUrl);
  }

  async function waitAfterLoginSubmit(maxWaitMs = CONFIG.postLoginWatchMs) {
    return new Promise((resolve) => {
      let settled = false;
      const finish = (result) => {
        if (settled) return;
        settled = true;
        state.onWrongCaptchaAlert = null;
        clearInterval(pollTimer);
        resolve(result);
      };

      state.onWrongCaptchaAlert = () => finish("wrong-captcha");

      const pollTimer = setInterval(() => {
        const wrongModal = findWrongCaptchaPopup();
        if (wrongModal) {
          dismissDialog(wrongModal);
          finish("wrong-captcha");
          return;
        }

        if (!/\/Masters\/BlkLogin/i.test(location.pathname)) {
          finish("success");
          return;
        }

        if (dismissVisibleModals()) {
          finish("success");
        }
      }, 400);

      setTimeout(() => finish("timeout"), maxWaitMs);
    });
  }

  async function handleLoginSuccess() {
    dismissVisibleModals();
    await sleep(300);
    await redirectToPaymentPage();
  }

  function fillLoginCredentials() {
    const userInput = findLoginInput("user");
    const passwordInput = findLoginInput("password");
    let didSomething = false;

    if (userInput) {
      setNativeValue(userInput, CONFIG.username);
      didSomething = true;
    }
    if (passwordInput) {
      setRawValue(passwordInput, CONFIG.password);
      passwordInput.dispatchEvent(new Event("blur", { bubbles: true }));
      didSomething = true;
    }

    if (!didSomething) {
      setStatus("Login fields were not found on this page.");
    }
    return didSomething;
  }

  async function runAutoLoginFlow() {
    if (state.loginFlowRunning) return;
    state.loginFlowRunning = true;
    installCaptchaAlertHandler();
    state.captchaAttempts = 0;

    while (state.captchaAttempts < CONFIG.maxCaptchaRetries) {
      state.captchaAttempts += 1;
      setStatus(`Captcha OCR attempt ${state.captchaAttempts}/${CONFIG.maxCaptchaRetries}`);

      if (!fillLoginCredentials()) {
        state.loginFlowRunning = false;
        return;
      }

      const img = await waitForCaptchaImage();
      if (!img) {
        setStatus("Captcha image not found; waiting...");
        await sleep(600);
        continue;
      }

      let captchaText = null;
      try {
        captchaText = await recognizeCaptcha(img);
      } catch (err) {
        setStatus(`OCR error: ${err.message || err}`);
        ensurePasswordFilled();
        refreshCaptcha();
        await sleep(900);
        continue;
      }

      if (!captchaText) {
        setStatus(`OCR result too short (<${CONFIG.captchaMinLength}); refreshing captcha.`);
        ensurePasswordFilled();
        refreshCaptcha();
        await sleep(900);
        continue;
      }

      const captchaInput = findCaptchaInput();
      if (!captchaInput) {
        setStatus("Captcha input not found.");
        state.loginFlowRunning = false;
        return;
      }

      setNativeValue(captchaInput, captchaText);
      await sleep(250);
      ensurePasswordFilled();

      if (!submitLoginForm()) {
        state.loginFlowRunning = false;
        return;
      }

      const outcome = await waitAfterLoginSubmit();
      if (outcome === "success") {
        setStatus("Login succeeded.");
        await handleLoginSuccess();
        state.loginFlowRunning = false;
        return;
      }

      if (outcome === "wrong-captcha") {
        setStatus("Wrong captcha detected; refreshing and retrying OCR.");
      } else {
        setStatus("Login still pending; refreshing captcha and retrying.");
      }

      ensurePasswordFilled();
      refreshCaptcha();
      await sleep(900);
    }

    setStatus(`Captcha OCR failed after ${CONFIG.maxCaptchaRetries} attempts.`);
    state.loginFlowRunning = false;
  }

  function fillLogin() {
    fillLoginCredentials();
    if (CONFIG.autoCaptcha) {
      runAutoLoginFlow();
      return;
    }

    const captchaInput = findCaptchaInput();
    if (captchaInput) captchaInput.focus();
    setStatus("Username/password filled. Enter CAPTCHA manually, then submit.");
  }

  function armPaymentRedirectAfterLogin() {
    if (!CONFIG.autoOpenPaymentAfterManualLogin || CONFIG.autoCaptcha) return;
    document.addEventListener("click", (event) => {
      const control = event.target.closest("button, input[type='button'], input[type='submit'], a");
      if (!control) return;
      const label = `${control.value || ""} ${control.textContent || ""}`.trim();
      if (/login/i.test(label)) {
        sessionStorage.setItem("tgsh-login-flow-started", "yes");
        setStatus("Login submitted manually; payment page will open after successful navigation.");
      }
    }, true);
  }

  function exactText(el) {
    return (el.textContent || "").replace(/\s+/g, " ").trim();
  }

  function findAndHighlightOrder() {
    const links = $$("#ccMain_grdBlkOrder tbody tr td a.gridlink");
    const match = links.find((link) => exactText(link) === CONFIG.orderId);
    if (!match) {
      state.orderLink = null;
      return null;
    }
    state.orderLink = match;
    return match;
  }

  function scrollToBottom() {
    try {
      window.scrollTo({
        top: document.documentElement.scrollHeight || document.body.scrollHeight,
        behavior: "smooth"
      });
      setStatus("Scrolled page down to transfer entry forms.");
    } catch (err) {
      // Fallback if smooth scrolling fails
      window.scrollTo(0, document.documentElement.scrollHeight || document.body.scrollHeight);
    }
  }

  function clickTargetOrder() {
    const link = state.orderLink || findAndHighlightOrder();
    if (!link) return;
    sessionStorage.setItem(`tgsh-order-clicked-${CONFIG.orderId}`, "yes");
    setStatus(`Instantly selecting order ${CONFIG.orderId}.`);
    
    // Execute page scroll down concurrently with the click framework action
    setTimeout(scrollToBottom, 150);

    if (link.href && link.href.includes("javascript:__doPostBack")) {
        try {
            const matches = link.href.match(/__doPostBack\('(.*?)','(.*?)'\)/);
            if (matches && matches[1] && typeof window.__doPostBack === "function") {
               window.__doPostBack(matches[1], matches[2] || '');
               return;
            }
        } catch(e) {
            setStatus("Direct __doPostBack dispatch fallback failed: " + e.message);
        }
    }
    link.click();
  }

  async function selectOption(select, wantedValue, wantedText) {
    if (!select) return false;
    const options = Array.from(select.options || []);
    const found = options.find((opt) => opt.value === wantedValue)
      || options.find((opt) => exactText(opt).toLowerCase() === String(wantedText).toLowerCase());
    if (!found) return false;
    if (select.value !== found.value) {
      select.value = found.value;
      dispatchInput(select);
    }
    return true;
  }

  async function fillTransferForm() {
    const district = $("#ccMain_ddlDistricts");
    const stockyard = $("#ccMain_ddlStockyard");
    const payment = $(`input[name='ctl00$ccMain$rbtPG'][value='${CONFIG.paymentMode}']`);

    const districtDone = await selectOption(district, CONFIG.districtValue, CONFIG.districtText);
    if (districtDone && district && district.value === CONFIG.districtValue && !stockyard) {
      setStatus("District selected. Waiting for stockyard field to load.");
      await sleep(1000);
    }

    const stockyardNow = $("#ccMain_ddlStockyard");
    const stockyardDone = await selectOption(stockyardNow, CONFIG.stockyardValue, CONFIG.stockyardText);
    if (stockyardDone && stockyardNow && stockyardNow.value === CONFIG.stockyardValue) {
      await sleep(400);
    }

    const paymentNow = $(`input[name='ctl00$ccMain$rbtPG'][value='${CONFIG.paymentMode}']`);
    let paymentDone = false;
    if (payment || paymentNow) {
      const radio = payment || paymentNow;
      radio.checked = true;
      dispatchInput(radio);
      paymentDone = true;
    }

    const parts = [
      districtDone ? "district ok" : "district not found",
      stockyardDone ? "stockyard ok" : "stockyard not ready/found",
      paymentDone ? `${CONFIG.paymentMode} selected` : "payment radio not found"
    ];
    setStatus(`${parts.join(", ")}. Review totals and click Pay manually.`);
    
    // Safety scroll reinforcement once variables load completely
    scrollToBottom();
  }

  function observePaymentPage() {
    runPaymentPageAssist();

    const observer = new MutationObserver(() => {
      window.clearTimeout(observePaymentPage.pending);
      observePaymentPage.pending = window.setTimeout(() => {
        runPaymentPageAssist();
      }, CONFIG.scanIntervalMs);
    });
    observer.observe(document.body, { childList: true, subtree: true });
    setStatus(`Watching for order ${CONFIG.orderId}.`);
  }

  function runPaymentPageAssist() {
    // 1. Core Priority: If the order link is on screen, click it instantly.
    const link = findAndHighlightOrder();
    const alreadyClicked = sessionStorage.getItem(`tgsh-order-clicked-${CONFIG.orderId}`) === "yes";
    
    if (link && CONFIG.autoSelectOrderOnPaymentPage && !alreadyClicked) {
      clickTargetOrder();
      return; 
    }

    // 2. Secondary Priority: Fill fields only if the link is gone (meaning the order is selected and details are showing).
    const hasTransferForm = Boolean($("#ccMain_ddlDistricts") || $("#ccMain_rbtPG"));
    if (hasTransferForm && CONFIG.autoFillTransferOnLoad) {
      fillTransferForm();
    }
  }

  function boot() {
    if (/\/Masters\/BlkLogin/i.test(location.pathname)) {
      installCaptchaAlertHandler();
      if (CONFIG.autoFillLoginOnLoad) fillLogin();
      armPaymentRedirectAfterLogin();
      return;
    }

    if (/\/Application\/BlkTransferPayment/i.test(location.pathname)) {
      // Clear clicked token on hard reload so it can retry if stuck
      if (!$("#ccMain_ddlDistricts")) {
         sessionStorage.removeItem(`tgsh-order-clicked-${CONFIG.orderId}`);
      }
      observePaymentPage();
      sessionStorage.removeItem("tgsh-login-flow-started");
      return;
    }

    if (
      CONFIG.autoOpenPaymentAfterManualLogin
      && sessionStorage.getItem("tgsh-login-flow-started") === "yes"
      && /\/TGSandBulkWorks\//i.test(location.pathname)
    ) {
      sessionStorage.removeItem("tgsh-login-flow-started");
      window.location.assign(CONFIG.paymentUrl);
    }
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", boot, { once: true });
  } else {
    boot();
  }
})();