document.addEventListener("runepresent", () => {
  send({ kind: "present", atMs: Math.round(performance.now()) });
}, { once: true });

document.addEventListener("runestage", (event) => {
  const detail = event && event.detail;
  if (!detail || typeof detail !== "object") return;
  const name = typeof detail.name === "string" ? detail.name : "";
  const atMs = Number.isFinite(detail.at) ? Math.round(detail.at) : 0;
  send({ kind: "stage", name, atMs });
});

const reportError = (name, message) => {
  send({
    kind: "error",
    name: typeof name === "string" && name ? name : "Error",
    message: typeof message === "string" ? message.slice(0, 200) : "",
  });
};

window.addEventListener("error", (event) => {
  reportError(event.error && event.error.name, event.message);
});

window.addEventListener("unhandledrejection", (event) => {
  const reason = event.reason;
  if (reason && typeof reason === "object") reportError(reason.name, reason.message);
  else reportError("UnhandledRejection", reason == null ? "" : String(reason));
});
