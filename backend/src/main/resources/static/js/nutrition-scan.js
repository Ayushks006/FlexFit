(function () {
    "use strict";

    var MAX_BYTES = 5 * 1024 * 1024;
    var ALLOWED_TYPES = ["image/jpeg", "image/jpg", "image/png", "image/webp"];

    var dialog = document.getElementById("aiFoodScanDialog");
    var openBtn = document.getElementById("openAiFoodScanBtn");
    if (!dialog || !openBtn) {
        return;
    }

    var el = {
        closeBtn: document.getElementById("aiFoodScanCloseBtn"),
        fileInput: document.getElementById("foodScanFileInput"),
        cameraStage: document.getElementById("foodScanCameraStage"),
        video: document.getElementById("foodScanVideo"),
        captureBtn: document.getElementById("foodScanCaptureBtn"),
        switchCamBtn: document.getElementById("foodScanSwitchCamBtn"),
        cancelCamBtn: document.getElementById("foodScanCancelCamBtn"),
        pickFileBtn: document.getElementById("foodScanPickFileBtn"),
        takePhotoBtn: document.getElementById("foodScanTakePhotoBtn"),
        clearBtn: document.getElementById("foodScanClearBtn"),
        previewWrap: document.getElementById("foodScanPreviewWrap"),
        previewImg: document.getElementById("foodScanPreviewImg"),
        fileMeta: document.getElementById("foodScanFileMeta"),
        alertBox: document.getElementById("foodScanAlert"),
        loadingBox: document.getElementById("foodScanLoading"),
        submitBtn: document.getElementById("foodScanSubmitBtn"),
        predictionsSection: document.getElementById("foodScanPredictionsSection"),
        modelBadge: document.getElementById("foodScanModelBadge"),
        lowConfBanner: document.getElementById("foodScanLowConfBanner"),
        candidatesList: document.getElementById("foodScanCandidatesList"),
        disclaimer: document.getElementById("foodScanDisclaimer"),
        searchInput: document.getElementById("foodScanSearchInput"),
        searchBtn: document.getElementById("foodScanSearchBtn"),
        searchStatus: document.getElementById("foodScanSearchStatus"),
        searchResults: document.getElementById("foodScanSearchResults"),
        reviewSection: document.getElementById("foodScanReviewSection"),
        reviewHeading: document.getElementById("scanReviewHeading"),
        reviewSource: document.getElementById("scanReviewSource"),
        reviewServingLabel: document.getElementById("scanReviewServingLabel"),
        revCalories: document.getElementById("scanRevCalories"),
        revProtein: document.getElementById("scanRevProtein"),
        revCarbs: document.getElementById("scanRevCarbs"),
        revFats: document.getElementById("scanRevFats"),
        multButtons: Array.from(document.querySelectorAll(".js-scan-mult")),
        customMultInput: document.getElementById("foodScanCustomMult"),
        manualLogLink: document.getElementById("foodScanManualLogLink"),
        mealTypeSelect: document.getElementById("foodScanMealType"),
        loggedDateInput: document.getElementById("foodScanLoggedDate"),
        confirmBtn: document.getElementById("foodScanConfirmBtn"),
        confirmAlert: document.getElementById("foodScanConfirmAlert"),
        confirmSuccess: document.getElementById("foodScanConfirmSuccess")
    };

    var state = {
        selectedFile: null,
        previewUrl: null,
        selectedFood: null,
        multiplier: 1.0,
        scanning: false,
        confirming: false,
        submissionId: null,
        cameraStream: null,
        facingMode: "environment"
    };

    function generateSubmissionId() {
        if (window.crypto && typeof window.crypto.randomUUID === "function") {
            return window.crypto.randomUUID();
        }
        return "scan-" + Date.now() + "-" + Math.random().toString(36).slice(2, 10);
    }

    function showAlert(msg) {
        if (!msg) {
            el.alertBox.hidden = true;
            el.alertBox.textContent = "";
            return;
        }
        el.alertBox.hidden = false;
        el.alertBox.textContent = msg;
    }

    function clearPreview() {
        if (state.previewUrl) {
            URL.revokeObjectURL(state.previewUrl);
            state.previewUrl = null;
        }
        state.selectedFile = null;
        el.fileInput.value = "";
        el.previewWrap.hidden = true;
        el.previewImg.removeAttribute("src");
        el.fileMeta.textContent = "";
        el.clearBtn.hidden = true;
        el.submitBtn.disabled = true;
        showAlert(null);
    }

    function handleFileSelected(file) {
        showAlert(null);
        if (!file) {
            return;
        }
        var mime = (file.type || "").toLowerCase();
        if (mime && ALLOWED_TYPES.indexOf(mime) === -1) {
            clearPreview();
            showAlert("Unsupported file type. Please choose a JPEG, PNG, or WebP image.");
            return;
        }
        if (file.size === 0) {
            clearPreview();
            showAlert("Selected image is empty.");
            return;
        }
        if (file.size > MAX_BYTES) {
            clearPreview();
            showAlert("Image exceeds the 5 MB maximum limit. Please choose a smaller photo.");
            return;
        }

        if (state.previewUrl) {
            URL.revokeObjectURL(state.previewUrl);
        }
        state.selectedFile = file;
        state.previewUrl = URL.createObjectURL(file);
        el.previewImg.src = state.previewUrl;
        el.fileMeta.textContent = file.name + " (" + Math.max(1, Math.round(file.size / 1024)) + " KB)";
        el.previewWrap.hidden = false;
        el.clearBtn.hidden = false;
        el.submitBtn.disabled = false;
    }

    function closeDialog() {
        if (typeof dialog.close === "function") {
            dialog.close();
        } else {
            dialog.removeAttribute("open");
        }
    }

    function selectFoodForReview(item) {
        if (el.confirmAlert) {
            el.confirmAlert.hidden = true;
            el.confirmAlert.textContent = "";
        }
        if (el.confirmSuccess) {
            el.confirmSuccess.hidden = true;
            el.confirmSuccess.textContent = "";
        }
        if (!item || !item.matched) {
            el.reviewSection.hidden = true;
            state.selectedFood = null;
            if (el.confirmBtn) el.confirmBtn.disabled = true;
            return;
        }
        state.selectedFood = item;
        state.submissionId = generateSubmissionId();
        el.reviewSection.hidden = false;
        el.reviewHeading.textContent = item.name;
        el.reviewSource.textContent = (item.isEstimated ? "Estimate · " : "Verified Source · ") + (item.dataSource || "Local Catalog");
        if (el.confirmBtn) el.confirmBtn.disabled = false;
        renderScaledMacros();
    }

    function renderScaledMacros() {
        if (!state.selectedFood) {
            return;
        }
        var m = state.multiplier;
        var f = state.selectedFood;
        var grams = f.servingWeightG ? Math.round(Number(f.servingWeightG) * m) : null;
        el.reviewServingLabel.textContent = m + "× (" + (f.servingSize || "1 serving") + (grams ? " -> ~" + grams + " g" : "") + ")";

        var cal = Math.round(Number(f.calories || 0) * m);
        var pro = (Number(f.proteinG || 0) * m).toFixed(1);
        var carb = (Number(f.carbsG || 0) * m).toFixed(1);
        var fat = (Number(f.fatsG || 0) * m).toFixed(1);

        el.revCalories.textContent = cal + " kcal";
        el.revProtein.textContent = pro + " g";
        el.revCarbs.textContent = carb + " g";
        el.revFats.textContent = fat + " g";
    }

    function setMultiplier(val) {
        var num = parseFloat(val);
        if (isNaN(num) || num < 0.25) num = 0.25;
        if (num > 10) num = 10;
        state.multiplier = num;
        state.submissionId = generateSubmissionId();
        el.customMultInput.value = String(num);
        el.multButtons.forEach(function (btn) {
            var bVal = parseFloat(btn.getAttribute("data-mult"));
            btn.classList.toggle("btn-primary", bVal === num);
            btn.classList.toggle("btn-secondary", bVal !== num);
        });
        renderScaledMacros();
    }

    function createCandidateCard(item, radioGroupName, idx, isSearch) {
        var label = document.createElement("label");
        label.className = "replace-alt-card";

        var radio = document.createElement("input");
        radio.type = "radio";
        radio.name = radioGroupName;
        radio.value = item.foodId || item.predictedLabel || item.name;
        radio.addEventListener("change", function () {
            if (item.matched) {
                selectFoodForReview(item);
            } else {
                el.reviewSection.hidden = true;
                showAlert("\"" + item.name + "\" has no catalog match. Use Manual Food Search below to pick the closest dish.");
            }
        });

        var body = document.createElement("div");
        body.className = "replace-alt-body";

        var titleRow = document.createElement("div");
        titleRow.className = "replace-alt-title-row";

        var strong = document.createElement("strong");
        strong.textContent = item.name;
        titleRow.appendChild(strong);

        if (!isSearch && typeof item.confidence === "number") {
            var pct = Math.round(item.confidence * 100);
            var band = item.confidenceLevel || "Low";
            var badge = document.createElement("span");
            badge.className = "scan-conf-badge scan-conf-" + band.toLowerCase();
            badge.textContent = band + " (" + pct + "%)";
            titleRow.appendChild(badge);
        } else if (item.matched) {
            var srcBadge = document.createElement("span");
            srcBadge.className = "status-pill";
            srcBadge.textContent = item.isEstimated ? "Recipe Estimate" : "Catalog Match";
            titleRow.appendChild(srcBadge);
        }

        body.appendChild(titleRow);

        var detail = document.createElement("div");
        if (item.matched) {
            detail.className = "replace-alt-macros font-metric";
            detail.textContent = (item.servingSize || "1 serving") + " · "
                + item.calories + " kcal • P " + item.proteinG + "g • C " + item.carbsG + "g • F " + item.fatsG + "g";
        } else {
            detail.className = "text-muted text-sm";
            detail.textContent = "Unmatched in nutrition catalog — no nutrition values invented. Use Manual Food Search below.";
        }
        body.appendChild(detail);

        label.appendChild(radio);
        label.appendChild(body);

        if (idx === 0 && item.matched && !isSearch) {
            radio.checked = true;
            selectFoodForReview(item);
        }
        return label;
    }

    function resolveUnavailableBadgeText(message) {
        var text = String(message || "").toLowerCase();
        if (text.indexOf("timed out") !== -1) {
            return "ML Timed Out";
        }
        if (text.indexOf("offline") !== -1 || text.indexOf("unreachable") !== -1) {
            return "ML Offline";
        }
        if (text.indexOf("model is currently unavailable") !== -1) {
            return "Model Unavailable";
        }
        if (text.indexOf("could not process") !== -1 || text.indexOf("invalid response") !== -1 || text.indexOf("unreadable") !== -1) {
            return "ML Error";
        }
        return "ML Unavailable";
    }

    function runScan() {
        if (!state.selectedFile || state.scanning) {
            return;
        }
        state.scanning = true;
        el.submitBtn.disabled = true;
        el.loadingBox.hidden = false;
        showAlert(null);

        var formData = new FormData();
        formData.append("image", state.selectedFile);

        var headers = { "Accept": "application/json" };
        var csrfToken = document.querySelector('meta[name="_csrf"]');
        var csrfHeader = document.querySelector('meta[name="_csrf_header"]');
        if (csrfToken && csrfHeader) {
            headers[csrfHeader.getAttribute("content")] = csrfToken.getAttribute("content");
        }

        fetch("/nutrition/scan", {
            method: "POST",
            headers: headers,
            body: formData,
            credentials: "same-origin"
        })
            .then(function (resp) {
                return resp.json().then(function (json) {
                    return { ok: resp.ok, status: resp.status, json: json };
                });
            })
            .then(function (res) {
                if (!res.ok || !res.json || res.json.success === false) {
                    var errMsg = (res.json && res.json.message) ? res.json.message : "Unable to scan image right now.";
                    showAlert(errMsg);
                    return;
                }

                var data = res.json.data || {};
                el.predictionsSection.hidden = false;
                el.candidatesList.innerHTML = "";
                el.disclaimer.textContent = data.disclaimer || "Nutrition values and AI predictions are estimates.";

                if (!data.mlServiceAvailable) {
                    el.modelBadge.textContent = resolveUnavailableBadgeText(data.message);
                    el.lowConfBanner.hidden = false;
                    el.lowConfBanner.textContent = data.message || "Image recognition is temporarily unavailable. Use Manual Food Search below.";
                    return;
                }

                el.modelBadge.textContent = data.modelName || "ONNX Local";
                el.lowConfBanner.hidden = !data.lowConfidence;
                if (data.lowConfidence && data.message) {
                    el.lowConfBanner.textContent = data.message;
                }

                var candidates = Array.isArray(data.candidates) ? data.candidates : [];
                if (candidates.length === 0) {
                    el.lowConfBanner.hidden = false;
                    el.lowConfBanner.textContent = "No predictions returned. Use Manual Food Search below.";
                    return;
                }

                candidates.forEach(function (item, idx) {
                    el.candidatesList.appendChild(createCandidateCard(item, "scanCandidate", idx, false));
                });
            })
            .catch(function () {
                showAlert("Network error while scanning photo. Please try again or use Manual Food Search below.");
            })
            .finally(function () {
                state.scanning = false;
                el.loadingBox.hidden = true;
                el.submitBtn.disabled = !state.selectedFile;
            });
    }

    function runCatalogSearch() {
        var q = (el.searchInput.value || "").trim();
        el.searchResults.innerHTML = "";
        if (!q) {
            el.searchStatus.hidden = false;
            el.searchStatus.textContent = "Enter a food name or alias (e.g. roti, chapati, dal, poha) to search.";
            return;
        }
        el.searchStatus.hidden = false;
        el.searchStatus.textContent = "Searching catalog...";

        fetch("/nutrition/foods/search?q=" + encodeURIComponent(q), {
            credentials: "same-origin",
            headers: { "Accept": "application/json" }
        })
            .then(function (resp) {
                if (!resp.ok) throw new Error("HTTP " + resp.status);
                return resp.json();
            })
            .then(function (json) {
                var items = (json && json.data) ? json.data : [];
                if (items.length === 0) {
                    el.searchStatus.textContent = "No matching foods in catalog. Use Manual Log a Meal below.";
                    return;
                }
                el.searchStatus.hidden = true;
                items.forEach(function (item, idx) {
                    el.searchResults.appendChild(createCandidateCard(item, "searchCandidate", idx, true));
                });
            })
            .catch(function () {
                el.searchStatus.hidden = false;
                el.searchStatus.textContent = "Unable to search food catalog right now.";
            });
    }

    openBtn.addEventListener("click", function () {
        if (typeof dialog.showModal === "function") {
            dialog.showModal();
        } else {
            dialog.setAttribute("open", "open");
        }
    });
    if (el.closeBtn) {
        el.closeBtn.addEventListener("click", closeDialog);
    }
    if (el.manualLogLink) {
        el.manualLogLink.addEventListener("click", closeDialog);
    }

    function stopCameraStream() {
        if (state.cameraStream) {
            state.cameraStream.getTracks().forEach(function (track) {
                track.stop();
            });
            state.cameraStream = null;
        }
        if (el.video) {
            el.video.srcObject = null;
        }
        if (el.cameraStage) {
            el.cameraStage.hidden = true;
        }
        if (el.switchCamBtn) {
            el.switchCamBtn.hidden = true;
        }
    }

    function updateSwitchCameraVisibility() {
        if (!el.switchCamBtn || !navigator.mediaDevices || typeof navigator.mediaDevices.enumerateDevices !== "function") {
            return;
        }
        navigator.mediaDevices.enumerateDevices()
            .then(function (devices) {
                var videoInputs = devices.filter(function (device) {
                    return device.kind === "videoinput";
                });
                el.switchCamBtn.hidden = videoInputs.length <= 1 || !state.cameraStream;
            })
            .catch(function () {
                el.switchCamBtn.hidden = true;
            });
    }

    function cameraErrorMessage(err) {
        var name = err && err.name ? err.name : "";
        if (name === "NotAllowedError" || name === "PermissionDeniedError") {
            return "Camera access was denied. Please allow camera permissions in your browser settings or use Choose Image.";
        }
        if (name === "NotFoundError" || name === "DevicesNotFoundError") {
            return "No camera device was found on this device. Please use Choose Image instead.";
        }
        if (name === "NotReadableError" || name === "TrackStartError") {
            return "Your camera is currently in use by another application or could not be started.";
        }
        if (name === "OverconstrainedError" || name === "ConstraintNotSatisfiedError") {
            return "The requested camera is unavailable on this device. Please use Choose Image instead.";
        }
        return "Unable to access camera. Please check browser permissions or use Choose Image.";
    }

    function attachCameraStream(stream) {
        if (!dialog.hasAttribute("open")) {
            stream.getTracks().forEach(function (track) {
                track.stop();
            });
            return;
        }
        clearPreview();
        state.cameraStream = stream;
        if (el.video) {
            el.video.srcObject = stream;
            el.video.play().catch(function () {});
        }
        if (el.cameraStage) {
            el.cameraStage.hidden = false;
        }
        updateSwitchCameraVisibility();
    }

    function startCamera(requestedFacingMode) {
        if (window.isSecureContext === false) {
            showAlert("Camera access requires HTTPS or localhost. Please use Choose Image instead.");
            return;
        }
        if (!navigator.mediaDevices || typeof navigator.mediaDevices.getUserMedia !== "function") {
            showAlert("Your browser does not support live camera capture. Please use Choose Image instead.");
            return;
        }

        showAlert(null);
        stopCameraStream();

        var facing = requestedFacingMode || state.facingMode || "environment";
        state.facingMode = facing;

        var preferredConstraints = {
            video: {
                facingMode: { ideal: facing },
                width: { ideal: 1280 },
                height: { ideal: 720 }
            },
            audio: false
        };

        navigator.mediaDevices.getUserMedia(preferredConstraints)
            .catch(function (err) {
                var name = err && err.name ? err.name : "";
                if (name === "OverconstrainedError" || name === "ConstraintNotSatisfiedError") {
                    return navigator.mediaDevices.getUserMedia({ video: true, audio: false });
                }
                throw err;
            })
            .then(attachCameraStream)
            .catch(function (err) {
                stopCameraStream();
                showAlert(cameraErrorMessage(err));
            });
    }

    function capturePhoto() {
        if (!state.cameraStream || !el.video) {
            return;
        }
        var width = el.video.videoWidth || 1280;
        var height = el.video.videoHeight || 720;
        var canvas = document.createElement("canvas");
        canvas.width = width;
        canvas.height = height;
        var ctx = canvas.getContext("2d");
        if (!ctx) {
            stopCameraStream();
            showAlert("Unable to capture photo from camera. Please try again.");
            return;
        }
        ctx.drawImage(el.video, 0, 0, width, height);
        canvas.toBlob(function (blob) {
            stopCameraStream();
            if (!blob) {
                showAlert("Failed to capture photo from camera. Please try again.");
                return;
            }
            var capturedFile = new File([blob], "camera-capture.jpg", { type: "image/jpeg" });
            handleFileSelected(capturedFile);
        }, "image/jpeg", 0.9);
    }

    function switchCamera() {
        var nextFacing = state.facingMode === "environment" ? "user" : "environment";
        startCamera(nextFacing);
    }

    if (el.closeBtn) {
        el.closeBtn.addEventListener("click", stopCameraStream);
    }
    if (el.manualLogLink) {
        el.manualLogLink.addEventListener("click", stopCameraStream);
    }
    dialog.addEventListener("close", stopCameraStream);
    document.addEventListener("visibilitychange", function () {
        if (document.hidden) {
            stopCameraStream();
        }
    });
    window.addEventListener("pagehide", stopCameraStream);
    window.addEventListener("beforeunload", stopCameraStream);

    el.pickFileBtn.addEventListener("click", function () {
        stopCameraStream();
        el.fileInput.click();
    });
    el.takePhotoBtn.addEventListener("click", function () {
        startCamera();
    });
    if (el.captureBtn) {
        el.captureBtn.addEventListener("click", capturePhoto);
    }
    if (el.switchCamBtn) {
        el.switchCamBtn.addEventListener("click", switchCamera);
    }
    if (el.cancelCamBtn) {
        el.cancelCamBtn.addEventListener("click", stopCameraStream);
    }
    el.fileInput.addEventListener("change", function () {
        handleFileSelected(el.fileInput.files && el.fileInput.files[0]);
    });
    el.clearBtn.addEventListener("click", clearPreview);
    el.submitBtn.addEventListener("click", runScan);

    el.searchBtn.addEventListener("click", runCatalogSearch);
    el.searchInput.addEventListener("keydown", function (e) {
        if (e.key === "Enter") {
            e.preventDefault();
            runCatalogSearch();
        }
    });

    el.multButtons.forEach(function (btn) {
        btn.addEventListener("click", function () {
            setMultiplier(btn.getAttribute("data-mult"));
        });
    });
    el.customMultInput.addEventListener("input", function () {
        setMultiplier(el.customMultInput.value);
    });

    if (el.mealTypeSelect) {
        el.mealTypeSelect.addEventListener("change", function () {
            state.submissionId = generateSubmissionId();
        });
    }
    if (el.loggedDateInput) {
        el.loggedDateInput.addEventListener("change", function () {
            state.submissionId = generateSubmissionId();
        });
    }

    if (el.confirmBtn) {
        el.confirmBtn.addEventListener("click", function () {
            if (!state.selectedFood || !state.selectedFood.foodId || state.confirming) {
                return;
            }
            state.confirming = true;
            el.confirmBtn.disabled = true;
            el.confirmAlert.hidden = true;
            el.confirmAlert.textContent = "";
            el.confirmSuccess.hidden = true;
            el.confirmSuccess.textContent = "";

            var payload = {
                foodId: state.selectedFood.foodId,
                mealType: el.mealTypeSelect ? el.mealTypeSelect.value : "Breakfast",
                servingMultiplier: state.multiplier,
                loggedDate: el.loggedDateInput && el.loggedDateInput.value ? el.loggedDateInput.value : null,
                submissionId: state.submissionId || generateSubmissionId()
            };

            var headers = {
                "Accept": "application/json",
                "Content-Type": "application/json"
            };
            var csrfToken = document.querySelector('meta[name="_csrf"]');
            var csrfHeader = document.querySelector('meta[name="_csrf_header"]');
            if (csrfToken && csrfHeader) {
                headers[csrfHeader.getAttribute("content")] = csrfToken.getAttribute("content");
            }

            fetch("/nutrition/scan/confirm", {
                method: "POST",
                headers: headers,
                body: JSON.stringify(payload),
                credentials: "same-origin"
            })
                .then(function (resp) {
                    return resp.json().then(function (json) {
                        return { ok: resp.ok, json: json };
                    });
                })
                .then(function (res) {
                    if (!res.ok || !res.json || res.json.success === false) {
                        var errMsg = (res.json && res.json.message) ? res.json.message : "Could not save scanned meal. Please try again.";
                        el.confirmAlert.hidden = false;
                        el.confirmAlert.textContent = errMsg;
                        state.confirming = false;
                        el.confirmBtn.disabled = false;
                        return;
                    }

                    el.confirmSuccess.hidden = false;
                    el.confirmSuccess.textContent = res.json.message || "Meal logged successfully.";
                    var targetDate = el.loggedDateInput && el.loggedDateInput.value
                        ? "?date=" + encodeURIComponent(el.loggedDateInput.value)
                        : "";
                    window.setTimeout(function () {
                        closeDialog();
                        window.location.href = "/nutrition" + targetDate;
                    }, 600);
                })
                .catch(function () {
                    el.confirmAlert.hidden = false;
                    el.confirmAlert.textContent = "Network error while saving meal. Your review selection is preserved—please retry.";
                    state.confirming = false;
                    el.confirmBtn.disabled = false;
                });
        });
    }
})();
