# Programmer: Michael Soto
# Date: 2026-12-05
# Version: 0.7.0
# Intent: Build the clips page and serve it, with the two APIs behind the same address.
# Decision: Two stages, like the services. The first has Node, installs exactly what
#           package-lock.json lists, runs the tests and builds the page; the second is
#           nginx alone, so Node and the sources never ship. nginx serves the built files
#           and passes /api to asset-api and /distribution to distribution-service, so the
#           browser talks to one address and neither service needs CORS. The unprivileged
#           nginx image runs as a non-root user and listens on 8080.

# ---- Stage 1: test and build the page ---------------------------------------------
FROM node:22-alpine AS build
WORKDIR /web

# Install packages on their own first, so this slow step is cached and only reruns when
# package.json or package-lock.json changes.
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund

COPY . .
RUN npm test && npm run build

# ---- Stage 2: serve it ------------------------------------------------------------
FROM nginxinc/nginx-unprivileged:1.31.7-alpine

COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /web/dist /usr/share/nginx/html

EXPOSE 8080

# nginx answers /healthz itself, so this checks the web server, not the services behind it.
HEALTHCHECK --interval=10s --timeout=3s --start-period=5s --retries=3 \
  CMD wget -q -O /dev/null http://127.0.0.1:8080/healthz || exit 1
