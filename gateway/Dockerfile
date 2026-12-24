FROM node:22-alpine
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --omit=dev
COPY server.mjs ledger.mjs ./
COPY redis ./redis
RUN mkdir /app/logs && chown node:node /app/logs
USER node
EXPOSE 8090
CMD ["node", "server.mjs"]
