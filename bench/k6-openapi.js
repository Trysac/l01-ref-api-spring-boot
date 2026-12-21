// Latency probe for runtime-tuning comparisons (docs/docker-phase.md, ADR-0010). Constant arrival
// rate on GET /openapi.json (about 78 KB of JSON, no auth, no per-user quota), so every request
// does the same allocation-heavy work and the run compares configurations, not features.
// docker run --rm -i --network aforo-l01_default -e RATE=300 \
//   grafana/k6:1.8.3@sha256:2cd9cd09e4119340a122aaf06f30cf3009c19db23b87954909fba0d3eda58e08 run - < bench/k6-openapi.js
import http from "k6/http";
import { check } from "k6";

const RATE = Number(__ENV.RATE || 300);
const BASE = __ENV.BASE || "http://api:8080";

export const options = {
  scenarios: {
    read: { executor: "constant-arrival-rate", rate: RATE, timeUnit: "1s", duration: __ENV.DURATION || "30s",
            preAllocatedVUs: 50, maxVUs: 400 },
  },
  summaryTrendStats: ["med", "p(95)", "p(99)", "max"],
};

export default function () {
  const r = http.get(`${BASE}/openapi.json`);
  check(r, { "200": (res) => res.status === 200 });
}
