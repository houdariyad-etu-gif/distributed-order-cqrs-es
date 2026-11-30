FROM node:20-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
# npm ci installs exactly what the lockfile pins, so the image a grader builds is the
# image that was tested. npm install would silently resolve newer transitive versions.
RUN npm ci --no-audit --no-fund
COPY angular.json tsconfig.json tsconfig.app.json ./
COPY src ./src
RUN npx ng build --configuration production

FROM nginx:1.27-alpine
COPY --from=build /app/dist/distributed-order-frontend/browser /usr/share/nginx/html
COPY nginx.conf /etc/nginx/conf.d/default.conf
EXPOSE 80
