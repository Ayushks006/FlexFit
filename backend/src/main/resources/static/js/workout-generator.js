(function () {
    "use strict";

    var openBtn = document.getElementById("openGeneratorModalBtn");
    var dialog = document.getElementById("workoutGeneratorDialog");
    if (!openBtn || !dialog) {
        return;
    }

    var closeBtn = document.getElementById("closeGeneratorModalBtn");
    var summaryEl = document.getElementById("generatorSummary");
    var alertEl = document.getElementById("generatorAlert");
    var loadingEl = document.getElementById("generatorLoading");

    var tabWorkoutsBtn = document.getElementById("genTabBtnWorkouts");
    var tabChallengesBtn = document.getElementById("genTabBtnChallenges");
    var panelWorkouts = document.getElementById("genPanelWorkouts");
    var panelChallenges = document.getElementById("genPanelChallenges");

    var workoutsList = document.getElementById("genWorkoutsList");
    var challengesList = document.getElementById("genChallengesList");

    var loadedOnce = false;

    function showError(msg) {
        if (!alertEl) {
            return;
        }
        alertEl.textContent = msg;
        alertEl.hidden = false;
    }

    function hideError() {
        if (alertEl) {
            alertEl.hidden = true;
            alertEl.textContent = "";
        }
    }

    function switchTab(tab) {
        var isWorkouts = tab === "workouts";
        tabWorkoutsBtn.classList.toggle("is-active", isWorkouts);
        tabWorkoutsBtn.setAttribute("aria-selected", isWorkouts ? "true" : "false");
        tabChallengesBtn.classList.toggle("is-active", !isWorkouts);
        tabChallengesBtn.setAttribute("aria-selected", !isWorkouts ? "true" : "false");
        panelWorkouts.hidden = !isWorkouts;
        panelChallenges.hidden = isWorkouts;
    }

    function renderWorkouts(workouts) {
        workoutsList.innerHTML = "";
        if (!Array.isArray(workouts) || workouts.length === 0) {
            var empty = document.createElement("p");
            empty.className = "text-muted text-sm";
            empty.textContent = "No additional workout plans available right now.";
            workoutsList.appendChild(empty);
            return;
        }

        workouts.forEach(function (plan, idx) {
            var card = document.createElement("article");
            card.className = "gen-card";

            var header = document.createElement("div");
            header.className = "gen-card-header";

            var titleWrap = document.createElement("div");
            var title = document.createElement("h4");
            title.className = "gen-card-title";
            title.textContent = plan.name || "Generated Workout";

            var meta = document.createElement("div");
            meta.className = "gen-card-meta font-metric";
            meta.textContent = (plan.difficulty || "Beginner") + " · " + (plan.estimatedDurationMin || 25) + " min";

            titleWrap.appendChild(title);
            titleWrap.appendChild(meta);

            var calBadge = document.createElement("span");
            calBadge.className = "gen-cal-estimate font-metric";
            calBadge.textContent = "Est. ~" + (plan.approximateCalories || 150) + " kcal";

            header.appendChild(titleWrap);
            header.appendChild(calBadge);

            var desc = document.createElement("p");
            desc.className = "text-muted text-sm gen-card-desc";
            desc.textContent = plan.description || "";

            var exList = document.createElement("div");
            exList.className = "gen-ex-list";

            (plan.exercises || []).forEach(function (ex) {
                var row = document.createElement("div");
                row.className = "gen-ex-row";

                var left = document.createElement("div");
                left.className = "gen-ex-left";
                var exName = document.createElement("strong");
                exName.textContent = ex.name || "Exercise";
                var exNote = document.createElement("span");
                exNote.className = "text-muted text-sm";
                exNote.textContent = ex.notes || "";
                left.appendChild(exName);
                left.appendChild(exNote);

                var right = document.createElement("span");
                right.className = "gen-ex-reps font-metric";
                right.textContent = ex.setsReps || "3 x 10";

                row.appendChild(left);
                row.appendChild(right);
                exList.appendChild(row);
            });

            var footer = document.createElement("div");
            footer.className = "gen-card-footer";

            var safety = document.createElement("span");
            safety.className = "text-muted text-sm gen-safety";
            safety.textContent = plan.safetyNote || "";

            var startBtn = document.createElement("a");
            startBtn.className = "btn btn-primary btn-sm";
            startBtn.href = "/workouts/active?generated=" + idx;
            startBtn.textContent = "Start Workout";

            footer.appendChild(safety);
            footer.appendChild(startBtn);

            card.appendChild(header);
            card.appendChild(desc);
            card.appendChild(exList);
            card.appendChild(footer);
            workoutsList.appendChild(card);
        });
    }

    function renderChallenges(challenges) {
        challengesList.innerHTML = "";
        if (!Array.isArray(challenges) || challenges.length === 0) {
            var empty = document.createElement("p");
            empty.className = "text-muted text-sm";
            empty.textContent = "No active challenges available right now.";
            challengesList.appendChild(empty);
            return;
        }

        challenges.forEach(function (ch) {
            var card = document.createElement("article");
            card.className = "gen-card";

            var header = document.createElement("div");
            header.className = "gen-card-header";

            var titleWrap = document.createElement("div");
            var title = document.createElement("h4");
            title.className = "gen-card-title";
            title.textContent = ch.title || "Challenge";

            var meta = document.createElement("div");
            meta.className = "gen-card-meta font-metric";
            meta.textContent = (ch.category || "Fitness") + " · Target: " + (ch.targetCount || 1) + " · +" + (ch.pointsReward || 0) + " pts on completion";

            titleWrap.appendChild(title);
            titleWrap.appendChild(meta);

            var statusPill = document.createElement("span");
            statusPill.className = "status-pill";
            if (ch.status === "Completed") {
                statusPill.classList.add("status-pill-success");
            } else if (ch.status === "In Progress") {
                statusPill.classList.add("status-pill-primary");
            }
            statusPill.textContent = ch.status || "Available";

            header.appendChild(titleWrap);
            header.appendChild(statusPill);

            var reason = document.createElement("p");
            reason.className = "gen-fit-reason text-sm";
            reason.textContent = ch.fitReason || "";

            var desc = document.createElement("p");
            desc.className = "text-muted text-sm gen-card-desc";
            desc.textContent = ch.description || "";

            var footer = document.createElement("div");
            footer.className = "gen-card-footer";

            if (ch.status === "Available") {
                var note = document.createElement("span");
                note.className = "text-muted text-sm";
                note.textContent = "Points awarded only after verified completion.";

                var joinBtn = document.createElement("button");
                joinBtn.type = "button";
                joinBtn.className = "btn btn-primary btn-sm";
                joinBtn.textContent = "Join Challenge";
                joinBtn.addEventListener("click", function () {
                    joinChallenge(ch.id, joinBtn, statusPill, note);
                });

                footer.appendChild(note);
                footer.appendChild(joinBtn);
            } else {
                var prog = document.createElement("span");
                prog.className = "text-muted text-sm font-metric";
                prog.textContent = "Progress: " + (ch.progressCount || 0) + " / " + (ch.targetCount || 1) + " (" + (ch.progressPercent || 0) + "%)";
                footer.appendChild(prog);
            }

            card.appendChild(header);
            card.appendChild(reason);
            card.appendChild(desc);
            card.appendChild(footer);
            challengesList.appendChild(card);
        });
    }

    function joinChallenge(challengeId, btn, statusPill, noteEl) {
        hideError();
        btn.disabled = true;
        btn.textContent = "Joining...";

        var headers = {
            "Accept": "application/json"
        };
        var csrfToken = document.querySelector('meta[name="_csrf"]');
        var csrfHeader = document.querySelector('meta[name="_csrf_header"]');
        if (csrfToken && csrfHeader && csrfToken.content && csrfHeader.content) {
            headers[csrfHeader.content] = csrfToken.content;
        }

        fetch("/api/v1/challenges/" + encodeURIComponent(challengeId) + "/join", {
            method: "POST",
            credentials: "same-origin",
            headers: headers
        })
            .then(function (resp) {
                return resp.json().catch(function () { return {}; }).then(function (body) {
                    if (!resp.ok || body.success === false) {
                        throw new Error(body.message || ("Could not join challenge (HTTP " + resp.status + ")"));
                    }
                    return body.data;
                });
            })
            .then(function (updated) {
                statusPill.textContent = (updated && updated.status) ? updated.status : "In Progress";
                statusPill.className = "status-pill status-pill-primary";
                if (noteEl) {
                    noteEl.textContent = "Joined! Progress updates automatically as you log workouts.";
                }
                btn.remove();
            })
            .catch(function (err) {
                showError(err && err.message ? err.message : "Unable to join challenge right now.");
                btn.disabled = false;
                btn.textContent = "Join Challenge";
            });
    }

    function loadGeneratorData() {
        hideError();
        if (loadingEl) {
            loadingEl.hidden = false;
        }
        fetch("/api/v1/workouts/generator", {
            method: "GET",
            credentials: "same-origin",
            headers: {
                "Accept": "application/json"
            }
        })
            .then(function (resp) {
                if (resp.status === 401) {
                    throw new Error("Please sign in again to generate personalized workouts and challenges.");
                }
                if (!resp.ok) {
                    throw new Error("Generator service returned HTTP " + resp.status + ".");
                }
                return resp.json();
            })
            .then(function (payload) {
                if (!payload || payload.success !== true || !payload.data) {
                    throw new Error("Received an unexpected response from the generator.");
                }
                loadedOnce = true;
                var data = payload.data;
                if (summaryEl && data.summary) {
                    summaryEl.textContent = data.summary;
                }
                renderWorkouts(data.generatedWorkouts);
                renderChallenges(data.suggestedChallenges);
            })
            .catch(function (err) {
                showError(err && err.message ? err.message : "Unable to load personalized suggestions.");
            })
            .finally(function () {
                if (loadingEl) {
                    loadingEl.hidden = true;
                }
            });
    }

    openBtn.addEventListener("click", function () {
        if (typeof dialog.showModal === "function") {
            dialog.showModal();
        } else {
            dialog.setAttribute("open", "open");
        }
        if (!loadedOnce) {
            loadGeneratorData();
        }
    });

    if (closeBtn) {
        closeBtn.addEventListener("click", function () {
            if (typeof dialog.close === "function") {
                dialog.close();
            } else {
                dialog.removeAttribute("open");
            }
        });
    }

    dialog.addEventListener("click", function (e) {
        if (e.target === dialog && typeof dialog.close === "function") {
            dialog.close();
        }
    });

    if (tabWorkoutsBtn && tabChallengesBtn) {
        tabWorkoutsBtn.addEventListener("click", function () { switchTab("workouts"); });
        tabChallengesBtn.addEventListener("click", function () { switchTab("challenges"); });
    }
})();
