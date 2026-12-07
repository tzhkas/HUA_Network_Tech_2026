// The Java API runs on the same machine that serves this page, on port 8080.
// Opening the page as http://<server-ip>:5173 from another device therefore
// automatically talks to http://<server-ip>:8080.
export const API_BASE = `http://${window.location.hostname}:8080`
