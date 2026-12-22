FROM node:22-bookworm-slim
COPY provider.mjs /test/provider.mjs
USER node
CMD ["node","/test/provider.mjs"]
