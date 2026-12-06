(function () {
    "use strict";

    const payload = window.FLEXFIT_ACTIVE_WORKOUT || {};
    const rawExercises = Array.isArray(payload.exercises) && payload.exercises.length > 0
        ? payload.exercises
        : [
            { name: "Bodyweight Squat", setsReps: "3 x 12 reps", restPeriod: "45s", notes: "Keep chest upright and knees tracking over toes." },
            { name: "Push-ups", setsReps: "3 x 10 reps", restPeriod: "45s", notes: "Maintain a straight plank line from shoulders to heels." },
            { name: "Forearm Plank", setsReps: "3 x 30s", restPeriod: "30s", notes: "Brace core and avoid hip sag." }
        ];

    function parseSetsReps(setsReps) {
        const text = String(setsReps || "3 x 10 reps");
        const setMatch = text.match(/(\d+)\s*[x×]/i);
        const repMatch = text.match(/[x×]\s*(\d+)/i) || text.match(/(\d+)\s*rep/i);
        return {
            targetSets: setMatch ? Math.max(1, parseInt(setMatch[1], 10)) : 3,
            targetReps: repMatch ? Math.max(1, parseInt(repMatch[1], 10)) : 10
        };
    }

    function parseRestSeconds(restPeriod) {
        const match = String(restPeriod || "45s").match(/(\d+)/);
        return match ? Math.max(10, Math.min(300, parseInt(match[1], 10))) : 45;
    }

    function detectAiRule(exerciseName) {
        const lower = String(exerciseName || "").toLowerCase();
        if (lower.includes("push-up") || lower.includes("pushup") || lower.includes("push up")) {
            return "pushup";
        }
        if (lower.includes("squat")) {
            return "squat";
        }
        return null;
    }

    const exercises = rawExercises.map((ex, idx) => {
        const parsed = parseSetsReps(ex.setsReps);
        return {
            index: idx,
            name: ex.name || ("Exercise " + (idx + 1)),
            setsReps: ex.setsReps || (parsed.targetSets + " x " + parsed.targetReps + " reps"),
            restSeconds: parseRestSeconds(ex.restPeriod),
            notes: ex.notes || "Control every repetition with steady breathing.",
            targetSets: parsed.targetSets,
            targetReps: parsed.targetReps,
            currentSet: 1,
            currentReps: 0,
            completed: false,
            verificationMethod: "Self-reported",
            aiSupportedRule: detectAiRule(ex.name)
        };
    });

    const state = {
        activeIndex: 0,
        running: false,
        paused: false,
        elapsedSeconds: 0,
        timerInterval: null,
        restRemaining: 0,
        restInterval: null,
        activeMode: "Self-reported", // "Self-reported" | "Device-assisted" | "AI-verified"
        isSubmitting: false,
        sensor: {
            active: false,
            listener: null,
            lastPeakAt: 0,
            aboveThreshold: false,
            probeTimer: null,
            receivedSample: false
        },
        camera: {
            stream: null,
            running: false,
            rafId: null,
            poseLandmarker: null,
            modelLoading: false,
            phase: "up", // "up" | "down"
            lastRepAt: 0,
            lastLightCheckAt: 0,
            lowVisibilitySince: null,
            lumaCanvas: null,
            lumaCtx: null
        }
    };

    // DOM Elements
    const el = {
        headerStep: document.getElementById("awHeaderStep"),
        liveStatus: document.getElementById("awLiveStatus"),
        sessionBadge: document.getElementById("awSessionBadge"),
        sessionBadgeText: document.getElementById("awSessionBadgeText"),
        timer: document.getElementById("awWorkoutTimer"),
        exTitle: document.getElementById("awCurrentExerciseTitle"),
        exTarget: document.getElementById("awCurrentExerciseTarget"),
        exNotes: document.getElementById("awCurrentExerciseNotes"),
        repsDisplay: document.getElementById("awCurrentRepsDisplay"),
        setDisplay: document.getElementById("awCurrentSetDisplay"),
        doneDisplay: document.getElementById("awExercisesDoneDisplay"),
        progressPct: document.getElementById("awProgressPercent"),
        progressBar: document.getElementById("awProgressBar"),
        progressFill: document.getElementById("awProgressFill"),
        startPauseBtn: document.getElementById("awStartPauseBtn"),
        startPauseLabel: document.getElementById("awStartPauseLabel"),
        completeSetBtn: document.getElementById("awCompleteSetBtn"),
        completeSetLabel: document.getElementById("awCompleteSetLabel"),
        addManualRepBtn: document.getElementById("awAddManualRepBtn"),
        finishBtn: document.getElementById("awFinishWorkoutBtn"),
        restBanner: document.getElementById("awRestBanner"),
        restNextLabel: document.getElementById("awRestNextLabel"),
        restCountdown: document.getElementById("awRestCountdown"),
        restAddBtn: document.getElementById("awRestAddBtn"),
        restSkipBtn: document.getElementById("awRestSkipBtn"),
        modeTabs: Array.from(document.querySelectorAll(".aw-mode-tab")),
        activeMethodLabel: document.getElementById("awActiveMethodLabel"),
        panelSelf: document.getElementById("awPanelSelf"),
        panelDevice: document.getElementById("awPanelDevice"),
        panelAi: document.getElementById("awPanelAi"),
        sensorStatusBox: document.getElementById("awSensorStatusBox"),
        startSensorBtn: document.getElementById("awStartSensorBtn"),
        stopSensorBtn: document.getElementById("awStopSensorBtn"),
        aiExerciseSelect: document.getElementById("awAiExerciseSelect"),
        aiNoticeBox: document.getElementById("awAiNoticeBox"),
        cameraVideo: document.getElementById("awCameraVideo"),
        cameraCanvas: document.getElementById("awCameraCanvas"),
        cameraPlaceholder: document.getElementById("awCameraPlaceholder"),
        aiRepOverlay: document.getElementById("awAiRepOverlay"),
        aiFormFeedback: document.getElementById("awAiFormFeedback"),
        startCameraBtn: document.getElementById("awStartCameraBtn"),
        stopCameraBtn: document.getElementById("awStopCameraBtn"),
        fallbackManualBtn: document.getElementById("awFallbackManualBtn"),
        queueList: document.getElementById("awExerciseQueue"),
        planSelect: document.getElementById("awPlanSelect"),
        summaryDialog: document.getElementById("awSummaryDialog"),
        sumDuration: document.getElementById("awSumDuration"),
        sumExercises: document.getElementById("awSumExercises"),
        sumMethod: document.getElementById("awSumMethod"),
        sumBreakdown: document.getElementById("awSumBreakdown"),
        sumServerNotice: document.getElementById("awSumServerNotice"),
        completeForm: document.getElementById("awCompleteForm"),
        formDurationMin: document.getElementById("awFormDurationMin"),
        formVerificationMethod: document.getElementById("awFormVerificationMethod"),
        formVerificationSummary: document.getElementById("awFormVerificationSummary"),
        saveWorkoutBtn: document.getElementById("awSaveWorkoutBtn"),
        cancelSummaryBtn: document.getElementById("awCancelSummaryBtn"),
        backLink: document.getElementById("awBackLink")
    };

    function formatTime(sec) {
        const m = Math.floor(sec / 60);
        const s = sec % 60;
        return String(m).padStart(2, "0") + ":" + String(s).padStart(2, "0");
    }

    function announce(text) {
        if (el.liveStatus) {
            el.liveStatus.textContent = text;
        }
    }

    function currentExercise() {
        return exercises[state.activeIndex];
    }

    function ensureStarted() {
        if (!state.running) {
            state.running = true;
            state.paused = false;
            startWorkoutTimer();
            render();
        } else if (state.paused) {
            state.paused = false;
            render();
        }
    }

    function startWorkoutTimer() {
        if (state.timerInterval) {
            return;
        }
        state.timerInterval = window.setInterval(() => {
            if (state.running && !state.paused) {
                state.elapsedSeconds += 1;
                el.timer.textContent = formatTime(state.elapsedSeconds);
            }
        }, 1000);
    }

    function toggleStartPause() {
        if (!state.running) {
            state.running = true;
            state.paused = false;
            startWorkoutTimer();
            announce("Workout started.");
        } else {
            state.paused = !state.paused;
            if (state.paused) {
                stopCamera();
                stopSensor();
                announce("Workout paused.");
            } else {
                announce("Workout resumed.");
            }
        }
        render();
    }

    function startRestTimer(seconds, nextExerciseName) {
        stopRestTimer();
        state.restRemaining = seconds;
        el.restBanner.hidden = false;
        el.restNextLabel.textContent = "Next: " + nextExerciseName;
        el.restCountdown.textContent = formatTime(state.restRemaining);
        announce("Rest started for " + seconds + " seconds.");

        state.restInterval = window.setInterval(() => {
            if (state.paused) {
                return;
            }
            state.restRemaining -= 1;
            if (state.restRemaining <= 0) {
                stopRestTimer();
                announce("Rest finished. Ready for next exercise.");
            } else {
                el.restCountdown.textContent = formatTime(state.restRemaining);
            }
        }, 1000);
    }

    function stopRestTimer() {
        if (state.restInterval) {
            window.clearInterval(state.restInterval);
            state.restInterval = null;
        }
        state.restRemaining = 0;
        el.restBanner.hidden = true;
    }

    function recordRep(sourceMethod) {
        ensureStarted();
        const ex = currentExercise();
        if (ex.completed) {
            return;
        }
        // Strict verification integrity: if user manually taps +1 Rep, mark as Self-reported
        ex.verificationMethod = sourceMethod;
        ex.currentReps += 1;

        if (ex.currentReps >= ex.targetReps) {
            advanceSetOrExercise(sourceMethod);
        } else {
            render();
        }
    }

    function advanceSetOrExercise(sourceMethod) {
        ensureStarted();
        const ex = currentExercise();
        if (ex.completed) {
            return;
        }

        // Never claim AI verification if completed manually
        if (sourceMethod === "Self-reported") {
            ex.verificationMethod = "Self-reported";
        } else if (sourceMethod === "Device-assisted" && ex.verificationMethod !== "Self-reported") {
            ex.verificationMethod = "Device-assisted";
        } else if (sourceMethod === "AI-verified" && ex.verificationMethod !== "Self-reported") {
            ex.verificationMethod = "AI-verified";
        }

        if (ex.currentSet < ex.targetSets) {
            ex.currentSet += 1;
            ex.currentReps = 0;
            startRestTimer(Math.min(30, ex.restSeconds), ex.name + " (Set " + ex.currentSet + ")");
            announce("Set completed. Rest timer started.");
        } else {
            ex.currentReps = ex.targetReps;
            ex.completed = true;
            const nextIdx = exercises.findIndex((item) => !item.completed);
            if (nextIdx !== -1) {
                const restSec = ex.restSeconds;
                state.activeIndex = nextIdx;
                syncAiRuleWithExercise();
                startRestTimer(restSec, exercises[nextIdx].name);
                announce(ex.name + " completed. Moving to " + exercises[nextIdx].name);
            } else {
                stopRestTimer();
                stopCamera();
                stopSensor();
                announce("All exercises completed! Ready to save workout.");
                openSummaryDialog();
            }
        }
        render();
    }

    function syncAiRuleWithExercise() {
        const ex = currentExercise();
        if (ex.aiSupportedRule && el.aiExerciseSelect) {
            el.aiExerciseSelect.value = ex.aiSupportedRule;
        }
        updateAiExerciseNotice();
    }

    function updateAiExerciseNotice() {
        const ex = currentExercise();
        if (state.activeMode !== "AI-verified") {
            return;
        }
        if (!ex.aiSupportedRule) {
            showAiNotice(
                "AI Pose Verification currently supports Squats and Push-ups. For \"" + ex.name +
                "\", you can still test Squat/Push-up pose tracking or switch to Self-reported / Device-assisted.",
                "warning"
            );
        } else {
            hideAiNotice();
        }
    }

    function setVerificationMode(mode) {
        if (mode !== "AI-verified") {
            stopCamera();
        }
        if (mode !== "Device-assisted") {
            stopSensor();
        }
        state.activeMode = mode;

        el.modeTabs.forEach((tab) => {
            tab.setAttribute("aria-pressed", tab.dataset.mode === mode ? "true" : "false");
        });

        el.panelSelf.hidden = mode !== "Self-reported";
        el.panelDevice.hidden = mode !== "Device-assisted";
        el.panelAi.hidden = mode !== "AI-verified";
        el.activeMethodLabel.textContent = mode;

        if (mode === "AI-verified") {
            syncAiRuleWithExercise();
        }
        render();
    }

    // ==================== DEVICE-ASSISTED (MOTION SENSORS) ====================
    async function startSensor() {
        if (!window.isSecureContext && location.hostname !== "localhost" && location.hostname !== "127.0.0.1") {
            setSensorStatus("Motion sensors require HTTPS or localhost. Use Self-reported mode instead.", "error");
            return;
        }
        if (typeof window.DeviceMotionEvent === "undefined") {
            setSensorStatus("DeviceMotionEvent is not supported on this browser/device. Use Self-reported or AI Camera.", "error");
            return;
        }

        if (typeof window.DeviceMotionEvent.requestPermission === "function") {
            try {
                const perm = await window.DeviceMotionEvent.requestPermission();
                if (perm !== "granted") {
                    setSensorStatus("Motion sensor permission denied. Falling back to Self-reported mode.", "error");
                    return;
                }
            } catch (err) {
                setSensorStatus("Unable to request motion sensor permission: " + err.message, "error");
                return;
            }
        }

        ensureStarted();
        state.sensor.active = true;
        state.sensor.receivedSample = false;
        state.sensor.lastPeakAt = 0;
        state.sensor.aboveThreshold = false;

        setSensorStatus("Calibrating motion sensor... Perform steady reps with your device secured.", "warning");
        el.startSensorBtn.hidden = true;
        el.stopSensorBtn.hidden = false;

        state.sensor.listener = function (event) {
            const acc = event.acceleration && event.acceleration.y !== null
                ? event.acceleration
                : event.accelerationIncludingGravity;
            if (!acc || (acc.x === null && acc.y === null && acc.z === null)) {
                return;
            }

            if (!state.sensor.receivedSample) {
                state.sensor.receivedSample = true;
                setSensorStatus("Device-assisted tracking active. Moving reps are counted automatically (no form verification).", "success");
            }

            const x = acc.x || 0;
            const y = acc.y || 0;
            const z = acc.z || 0;
            const mag = Math.sqrt(x * x + y * y + z * z);

            // Detect dynamic peak above threshold (works for both linear accel & gravity-included delta)
            const threshold = event.acceleration && event.acceleration.y !== null ? 3.2 : 12.8;
            const release = event.acceleration && event.acceleration.y !== null ? 1.5 : 10.5;
            const now = Date.now();

            if (!state.sensor.aboveThreshold && mag > threshold && (now - state.sensor.lastPeakAt) > 650) {
                state.sensor.aboveThreshold = true;
                state.sensor.lastPeakAt = now;
                if (state.running && !state.paused && state.activeMode === "Device-assisted") {
                    recordRep("Device-assisted");
                }
            } else if (state.sensor.aboveThreshold && mag < release) {
                state.sensor.aboveThreshold = false;
            }
        };

        window.addEventListener("devicemotion", state.sensor.listener);

        state.sensor.probeTimer = window.setTimeout(() => {
            if (state.sensor.active && !state.sensor.receivedSample) {
                setSensorStatus(
                    "No motion sensor data detected (typical on desktop/laptop browsers). Please switch to Self-reported or AI Camera.",
                    "warning"
                );
            }
        }, 1800);
    }

    function stopSensor() {
        if (state.sensor.probeTimer) {
            window.clearTimeout(state.sensor.probeTimer);
            state.sensor.probeTimer = null;
        }
        if (state.sensor.listener) {
            window.removeEventListener("devicemotion", state.sensor.listener);
            state.sensor.listener = null;
        }
        state.sensor.active = false;
        el.startSensorBtn.hidden = false;
        el.stopSensorBtn.hidden = true;
    }

    function setSensorStatus(msg, level) {
        el.sensorStatusBox.textContent = msg;
        el.sensorStatusBox.className = "aw-notice" + (level ? " aw-notice-" + level : "");
    }

    // ==================== AI POSE VERIFICATION (MEDIAPIPE) ====================
    function showAiNotice(msg, level) {
        el.aiNoticeBox.hidden = false;
        el.aiNoticeBox.textContent = msg;
        el.aiNoticeBox.className = "aw-notice" + (level ? " aw-notice-" + level : "");
    }

    function hideAiNotice() {
        el.aiNoticeBox.hidden = true;
        el.aiNoticeBox.textContent = "";
    }

    function computeAngle(a, b, c) {
        const abX = a.x - b.x;
        const abY = a.y - b.y;
        const cbX = c.x - b.x;
        const cbY = c.y - b.y;
        const dot = abX * cbX + abY * cbY;
        const magAB = Math.hypot(abX, abY);
        const magCB = Math.hypot(cbX, cbY);
        if (magAB === 0 || magCB === 0) {
            return 180;
        }
        const cos = Math.max(-1, Math.min(1, dot / (magAB * magCB)));
        return (Math.acos(cos) * 180) / Math.PI;
    }

    function pickBestSide(landmarks, leftIndices, rightIndices) {
        const leftVis = leftIndices.reduce((acc, idx) => acc + (landmarks[idx]?.visibility ?? 0), 0) / leftIndices.length;
        const rightVis = rightIndices.reduce((acc, idx) => acc + (landmarks[idx]?.visibility ?? 0), 0) / rightIndices.length;
        return leftVis >= rightVis
            ? { indices: leftIndices, visibility: leftVis }
            : { indices: rightIndices, visibility: rightVis };
    }

    function evaluateSquat(landmarks) {
        // Hip(23/24), Knee(25/26), Ankle(27/28), Shoulder(11/12)
        const side = pickBestSide(landmarks, [11, 23, 25, 27], [12, 24, 26, 28]);
        if (side.visibility < 0.45) {
            return { visible: false, feedback: "Step back so hips & knees are visible" };
        }
        const [shIdx, hipIdx, kneeIdx, ankleIdx] = side.indices;
        const kneeAngle = computeAngle(landmarks[hipIdx], landmarks[kneeIdx], landmarks[ankleIdx]);
        const hipAboveKnee = landmarks[hipIdx].y < landmarks[kneeIdx].y;

        if (state.camera.phase === "up" && kneeAngle < 108) {
            state.camera.phase = "down";
            return {
                visible: true,
                repCompleted: false,
                feedback: hipAboveKnee ? "Lower slightly for parallel depth" : "Good depth! Drive up"
            };
        }
        if (state.camera.phase === "down" && kneeAngle > 155) {
            const now = Date.now();
            state.camera.phase = "up";
            if (now - state.camera.lastRepAt > 550) {
                state.camera.lastRepAt = now;
                return { visible: true, repCompleted: true, feedback: "Great squat rep!" };
            }
        }
        return {
            visible: true,
            repCompleted: false,
            feedback: state.camera.phase === "down" ? "Drive through heels to stand" : "Squat down to parallel"
        };
    }

    function evaluatePushup(landmarks) {
        // Shoulder(11/12), Elbow(13/14), Wrist(15/16), Hip(23/24), Ankle(27/28)
        const side = pickBestSide(landmarks, [11, 13, 15, 23], [12, 14, 16, 24]);
        if (side.visibility < 0.45) {
            return { visible: false, feedback: "Position camera sideways to see arms" };
        }
        const [shIdx, elbowIdx, wristIdx, hipIdx] = side.indices;
        const elbowAngle = computeAngle(landmarks[shIdx], landmarks[elbowIdx], landmarks[wristIdx]);

        if (state.camera.phase === "up" && elbowAngle < 100) {
            state.camera.phase = "down";
            return { visible: true, repCompleted: false, feedback: "Good depth! Press back up" };
        }
        if (state.camera.phase === "down" && elbowAngle > 152) {
            const now = Date.now();
            state.camera.phase = "up";
            if (now - state.camera.lastRepAt > 550) {
                state.camera.lastRepAt = now;
                return { visible: true, repCompleted: true, feedback: "Clean push-up rep!" };
            }
        }
        return {
            visible: true,
            repCompleted: false,
            feedback: state.camera.phase === "down" ? "Lock out elbows at top" : "Lower chest toward floor"
        };
    }

    function checkLighting(video) {
        const now = Date.now();
        if (now - state.camera.lastLightCheckAt < 1500) {
            return false;
        }
        state.camera.lastLightCheckAt = now;
        if (!state.camera.lumaCanvas) {
            state.camera.lumaCanvas = document.createElement("canvas");
            state.camera.lumaCanvas.width = 32;
            state.camera.lumaCanvas.height = 24;
            state.camera.lumaCtx = state.camera.lumaCanvas.getContext("2d", { willReadFrequently: true });
        }
        try {
            state.camera.lumaCtx.drawImage(video, 0, 0, 32, 24);
            const data = state.camera.lumaCtx.getImageData(0, 0, 32, 24).data;
            let sum = 0;
            for (let i = 0; i < data.length; i += 4) {
                sum += 0.299 * data[i] + 0.587 * data[i + 1] + 0.114 * data[i + 2];
            }
            const avgLuma = sum / (32 * 24);
            return avgLuma < 35;
        } catch (e) {
            return false;
        }
    }

    function drawLandmarks(ctx, landmarks, width, height) {
        ctx.clearRect(0, 0, width, height);
        const connections = [
            [11, 12], [11, 13], [13, 15], [12, 14], [14, 16],
            [11, 23], [12, 24], [23, 24],
            [23, 25], [25, 27], [24, 26], [26, 28]
        ];
        ctx.strokeStyle = "#FFB4A8";
        ctx.lineWidth = 3;
        connections.forEach(([i, j]) => {
            const a = landmarks[i];
            const b = landmarks[j];
            if (a && b && (a.visibility ?? 1) > 0.4 && (b.visibility ?? 1) > 0.4) {
                ctx.beginPath();
                ctx.moveTo(a.x * width, a.y * height);
                ctx.lineTo(b.x * width, b.y * height);
                ctx.stroke();
            }
        });
        ctx.fillStyle = "#A62216";
        landmarks.forEach((lm) => {
            if ((lm.visibility ?? 1) > 0.45) {
                ctx.beginPath();
                ctx.arc(lm.x * width, lm.y * height, 4, 0, 2 * Math.PI);
                ctx.fill();
            }
        });
    }

    async function loadPoseLandmarker() {
        if (state.camera.poseLandmarker) {
            return state.camera.poseLandmarker;
        }
        state.camera.modelLoading = true;
        showAiNotice("Loading local MediaPipe Pose model (runs 100% in your browser)...", "");
        try {
            const vision = await import("https://cdn.jsdelivr.net/npm/@mediapipe/tasks-vision@0.10.14/vision_bundle.mjs");
            const fileset = await vision.FilesetResolver.forVisionTasks(
                "https://cdn.jsdelivr.net/npm/@mediapipe/tasks-vision@0.10.14/wasm"
            );
            state.camera.poseLandmarker = await vision.PoseLandmarker.createFromOptions(fileset, {
                baseOptions: {
                    modelAssetPath: "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_lite/float16/1/pose_landmarker_lite.task",
                    delegate: "GPU"
                },
                runningMode: "VIDEO",
                numPoses: 1
            });
            hideAiNotice();
            return state.camera.poseLandmarker;
        } catch (err) {
            throw new Error("Could not initialize local MediaPipe Pose (" + (err && err.message ? err.message : "network/WebGL unavailable") + ").");
        } finally {
            state.camera.modelLoading = false;
        }
    }

    async function startCamera() {
        if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
            showAiNotice("Camera API is unavailable in this browser or non-HTTPS context. Switch to Self-reported mode.", "error");
            return;
        }
        el.startCameraBtn.disabled = true;
        try {
            const stream = await navigator.mediaDevices.getUserMedia({
                video: { facingMode: "user", width: { ideal: 640 }, height: { ideal: 480 } },
                audio: false
            });
            state.camera.stream = stream;
            el.cameraVideo.srcObject = stream;
            await el.cameraVideo.play();

            el.cameraVideo.hidden = false;
            el.cameraCanvas.hidden = false;
            el.cameraPlaceholder.hidden = true;
            el.startCameraBtn.hidden = true;
            el.stopCameraBtn.hidden = false;

            const landmarker = await loadPoseLandmarker();
            ensureStarted();
            state.camera.running = true;
            state.camera.phase = "up";
            state.camera.lowVisibilitySince = null;
            el.aiFormFeedback.textContent = "Tracking active";
            render();

            const ctx = el.cameraCanvas.getContext("2d");
            let lastVideoTime = -1;

            const loop = () => {
                if (!state.camera.running || !state.camera.stream) {
                    return;
                }
                if (el.cameraVideo.readyState >= 2 && el.cameraVideo.currentTime !== lastVideoTime) {
                    lastVideoTime = el.cameraVideo.currentTime;
                    el.cameraCanvas.width = el.cameraVideo.videoWidth || 640;
                    el.cameraCanvas.height = el.cameraVideo.videoHeight || 480;

                    if (checkLighting(el.cameraVideo)) {
                        showAiNotice("Poor lighting detected. Move to a brighter area or switch to Self-reported.", "warning");
                    }

                    try {
                        const result = landmarker.detectForVideo(el.cameraVideo, performance.now());
                        if (result && result.landmarks && result.landmarks.length > 0) {
                            const lms = result.landmarks[0];
                            drawLandmarks(ctx, lms, el.cameraCanvas.width, el.cameraCanvas.height);

                            const rule = el.aiExerciseSelect.value === "pushup" ? "pushup" : "squat";
                            const evalRes = rule === "pushup" ? evaluatePushup(lms) : evaluateSquat(lms);
                            el.aiFormFeedback.textContent = evalRes.feedback;

                            if (!evalRes.visible) {
                                if (!state.camera.lowVisibilitySince) {
                                    state.camera.lowVisibilitySince = Date.now();
                                } else if (Date.now() - state.camera.lowVisibilitySince > 2200) {
                                    showAiNotice("Camera positioning issue: " + evalRes.feedback, "warning");
                                }
                            } else {
                                state.camera.lowVisibilitySince = null;
                                if (evalRes.repCompleted && state.running && !state.paused) {
                                    recordRep("AI-verified");
                                }
                            }
                        } else {
                            ctx.clearRect(0, 0, el.cameraCanvas.width, el.cameraCanvas.height);
                            el.aiFormFeedback.textContent = "No person detected in frame";
                        }
                    } catch (detectErr) {
                        el.aiFormFeedback.textContent = "Frame skipped";
                    }
                }
                state.camera.rafId = window.requestAnimationFrame(loop);
            };
            state.camera.rafId = window.requestAnimationFrame(loop);
        } catch (err) {
            stopCamera();
            let friendly = "Unable to start AI camera.";
            if (err && (err.name === "NotAllowedError" || err.name === "PermissionDeniedError")) {
                friendly = "Camera permission was denied. No problem — use Self-reported or Device-assisted mode instead.";
            } else if (err && err.name === "NotFoundError") {
                friendly = "No camera device found on this system. Use Self-reported mode instead.";
            } else if (err && err.message) {
                friendly = err.message + " You can continue with Self-reported mode.";
            }
            showAiNotice(friendly, "error");
        } finally {
            el.startCameraBtn.disabled = false;
        }
    }

    function stopCamera() {
        state.camera.running = false;
        if (state.camera.rafId) {
            window.cancelAnimationFrame(state.camera.rafId);
            state.camera.rafId = null;
        }
        if (state.camera.stream) {
            state.camera.stream.getTracks().forEach((track) => track.stop());
            state.camera.stream = null;
        }
        if (el.cameraVideo) {
            el.cameraVideo.srcObject = null;
            el.cameraVideo.hidden = true;
        }
        if (el.cameraCanvas) {
            el.cameraCanvas.hidden = true;
        }
        if (el.cameraPlaceholder) {
            el.cameraPlaceholder.hidden = false;
        }
        if (el.startCameraBtn) {
            el.startCameraBtn.hidden = false;
        }
        if (el.stopCameraBtn) {
            el.stopCameraBtn.hidden = true;
        }
        if (el.aiFormFeedback) {
            el.aiFormFeedback.textContent = "Camera stopped";
        }
    }

    // ==================== SUMMARY & PERSISTENCE ====================
    function computeOverallVerification() {
        const counts = { "AI-verified": 0, "Device-assisted": 0, "Self-reported": 0 };
        exercises.forEach((ex) => {
            if (ex.completed || ex.currentReps > 0 || ex.currentSet > 1) {
                counts[ex.verificationMethod] = (counts[ex.verificationMethod] || 0) + 1;
            }
        });

        let method = "Self-reported";
        if (counts["AI-verified"] > 0 && counts["Self-reported"] === 0 && counts["Device-assisted"] === 0) {
            method = "AI-verified";
        } else if (counts["Device-assisted"] > 0 && counts["Self-reported"] === 0 && counts["AI-verified"] === 0) {
            method = "Device-assisted";
        } else if (counts["AI-verified"] > 0 && counts["Self-reported"] === 0) {
            method = "AI-verified";
        }

        const breakdownParts = [];
        if (counts["AI-verified"] > 0) breakdownParts.push("AI-verified: " + counts["AI-verified"]);
        if (counts["Device-assisted"] > 0) breakdownParts.push("Device-assisted: " + counts["Device-assisted"]);
        if (counts["Self-reported"] > 0 || breakdownParts.length === 0) {
            breakdownParts.push("Self-reported: " + (counts["Self-reported"] || exercises.filter((e) => e.completed).length || 0));
        }

        return { method, summary: breakdownParts.join(", ") };
    }

    function openSummaryDialog() {
        stopCamera();
        stopSensor();
        stopRestTimer();
        state.paused = true;
        render();

        const completedCount = exercises.filter((e) => e.completed).length;
        const durationMin = Math.max(1, Math.round(state.elapsedSeconds / 60));
        const ver = computeOverallVerification();

        el.sumDuration.textContent = formatTime(state.elapsedSeconds);
        el.sumExercises.textContent = completedCount + " / " + exercises.length;
        el.sumMethod.textContent = ver.method;
        el.sumBreakdown.textContent = "Verification breakdown: " + ver.summary + " (" + durationMin + " min logged).";

        el.formDurationMin.value = String(durationMin);
        el.formVerificationMethod.value = ver.method;
        el.formVerificationSummary.value = ver.summary;
        el.sumServerNotice.hidden = true;

        if (typeof el.summaryDialog.showModal === "function") {
            el.summaryDialog.showModal();
        } else {
            el.summaryDialog.setAttribute("open", "open");
        }
    }

    async function handleSaveSubmit(event) {
        event.preventDefault();
        if (state.isSubmitting) {
            return;
        }
        state.isSubmitting = true;
        el.saveWorkoutBtn.disabled = true;

        const csrfToken = document.querySelector('meta[name="_csrf"]')?.getAttribute("content");
        const csrfHeader = document.querySelector('meta[name="_csrf_header"]')?.getAttribute("content");
        const body = new URLSearchParams(new FormData(el.completeForm));

        try {
            const headers = {
                "Accept": "application/json",
                "X-Requested-With": "XMLHttpRequest",
                "Content-Type": "application/x-www-form-urlencoded;charset=UTF-8"
            };
            if (csrfToken && csrfHeader) {
                headers[csrfHeader] = csrfToken;
            }

            const resp = await fetch(el.completeForm.getAttribute("action"), {
                method: "POST",
                headers,
                body: body.toString(),
                credentials: "same-origin"
            });

            if (!resp.ok) {
                throw new Error("Server returned HTTP " + resp.status);
            }
            const json = await resp.json();
            const data = json && json.data ? json.data : {};
            el.sumServerNotice.hidden = false;
            el.sumServerNotice.className = "aw-notice " + (data.duplicate ? "aw-notice-warning" : "aw-notice-success");
            el.sumServerNotice.textContent = (json && json.message) || "Workout saved!";
            window.setTimeout(() => {
                window.location.href = "/workouts";
            }, 900);
        } catch (err) {
            // Fall back to standard form submit if fetch fails
            el.completeForm.submit();
        }
    }

    // ==================== RENDERING ====================
    function render() {
        const ex = currentExercise();
        const doneCount = exercises.filter((e) => e.completed).length;
        const pct = Math.round((doneCount / exercises.length) * 100);

        el.headerStep.textContent = "Exercise " + (state.activeIndex + 1) + " of " + exercises.length + " · Set " + ex.currentSet + " of " + ex.targetSets;
        el.exTitle.textContent = ex.name;
        el.exTarget.textContent = ex.setsReps + " · Rest " + ex.restSeconds + "s";
        el.exNotes.textContent = ex.notes;
        el.repsDisplay.textContent = ex.currentReps + " / " + ex.targetReps;
        el.setDisplay.textContent = ex.currentSet + " / " + ex.targetSets;
        el.doneDisplay.textContent = doneCount + " / " + exercises.length;
        el.progressPct.textContent = pct + "%";
        el.progressFill.style.width = pct + "%";
        el.progressBar.setAttribute("aria-valuenow", String(pct));
        el.aiRepOverlay.textContent = ex.currentReps + " / " + ex.targetReps;

        if (!state.running) {
            el.startPauseLabel.textContent = "Start Workout";
            el.sessionBadgeText.textContent = state.activeMode + " · Ready";
            el.sessionBadge.classList.remove("is-verified");
        } else if (state.paused) {
            el.startPauseLabel.textContent = "Resume";
            el.sessionBadgeText.textContent = "Paused";
            el.sessionBadge.classList.remove("is-verified");
        } else {
            el.startPauseLabel.textContent = "Pause";
            el.sessionBadgeText.textContent = state.activeMode + " · Active";
            el.sessionBadge.classList.toggle("is-verified", state.activeMode === "AI-verified" && state.camera.running);
        }

        el.completeSetLabel.textContent = ex.currentSet < ex.targetSets ? "Complete Set" : "Complete Exercise";

        // Render Exercise Queue
        el.queueList.innerHTML = "";
        exercises.forEach((item, idx) => {
            const li = document.createElement("li");
            li.className = "aw-queue-item"
                + (idx === state.activeIndex ? " is-active" : "")
                + (item.completed ? " is-done" : "");
            li.setAttribute("tabindex", "0");
            li.setAttribute("role", "button");
            li.setAttribute("aria-label", item.name + ", " + item.setsReps + (item.completed ? ", completed" : ""));

            const left = document.createElement("div");
            const title = document.createElement("strong");
            title.style.display = "block";
            title.style.fontSize = "14px";
            title.textContent = (idx + 1) + ". " + item.name;
            const sub = document.createElement("span");
            sub.style.fontSize = "12px";
            sub.style.color = "var(--dark-muted)";
            sub.textContent = item.setsReps + " · Rest " + item.restSeconds + "s";
            left.appendChild(title);
            left.appendChild(sub);

            const chip = document.createElement("span");
            chip.className = "aw-verify-chip"
                + (item.verificationMethod === "AI-verified" ? " is-ai" : "")
                + (item.verificationMethod === "Device-assisted" ? " is-device" : "");
            chip.textContent = item.completed ? ("Done · " + item.verificationMethod) : item.verificationMethod;

            li.appendChild(left);
            li.appendChild(chip);

            const selectExercise = () => {
                state.activeIndex = idx;
                syncAiRuleWithExercise();
                render();
            };
            li.addEventListener("click", selectExercise);
            li.addEventListener("keydown", (e) => {
                if (e.key === "Enter" || e.key === " ") {
                    e.preventDefault();
                    selectExercise();
                }
            });

            el.queueList.appendChild(li);
        });
    }

    // ==================== EVENT WIRING & PRIVACY CLEANUP ====================
    el.startPauseBtn.addEventListener("click", toggleStartPause);
    el.addManualRepBtn.addEventListener("click", () => recordRep("Self-reported"));
    el.completeSetBtn.addEventListener("click", () => advanceSetOrExercise("Self-reported"));
    el.finishBtn.addEventListener("click", openSummaryDialog);

    el.restAddBtn.addEventListener("click", () => {
        state.restRemaining += 15;
        el.restCountdown.textContent = formatTime(state.restRemaining);
    });
    el.restSkipBtn.addEventListener("click", stopRestTimer);

    el.modeTabs.forEach((tab) => {
        tab.addEventListener("click", () => setVerificationMode(tab.dataset.mode));
    });

    el.startSensorBtn.addEventListener("click", startSensor);
    el.stopSensorBtn.addEventListener("click", () => {
        stopSensor();
        setSensorStatus("Motion sensor stopped.", "");
    });

    el.startCameraBtn.addEventListener("click", startCamera);
    el.stopCameraBtn.addEventListener("click", stopCamera);
    el.fallbackManualBtn.addEventListener("click", () => setVerificationMode("Self-reported"));

    if (el.planSelect) {
        el.planSelect.addEventListener("change", () => {
            stopCamera();
            stopSensor();
            window.location.href = "/workouts/active?plan=" + encodeURIComponent(el.planSelect.value);
        });
    }

    el.cancelSummaryBtn.addEventListener("click", () => {
        if (typeof el.summaryDialog.close === "function") {
            el.summaryDialog.close();
        } else {
            el.summaryDialog.removeAttribute("open");
        }
        state.paused = false;
        render();
    });

    el.completeForm.addEventListener("submit", handleSaveSubmit);

    // Privacy cleanup: always stop camera & sensor tracks when leaving or hiding tab
    document.addEventListener("visibilitychange", () => {
        if (document.hidden) {
            stopCamera();
            stopSensor();
        }
    });
    window.addEventListener("pagehide", () => {
        stopCamera();
        stopSensor();
    });
    window.addEventListener("beforeunload", () => {
        stopCamera();
        stopSensor();
    });
    if (el.backLink) {
        el.backLink.addEventListener("click", () => {
            stopCamera();
            stopSensor();
        });
    }

    // Initial render
    syncAiRuleWithExercise();
    render();
})();
