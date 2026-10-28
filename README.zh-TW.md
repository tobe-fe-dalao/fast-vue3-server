# fast-vue3-server

[English](./README.md) · [简体中文](./README.zh-CN.md) · [繁體中文（台灣）](./README.zh-TW.md) · [繁體中文（香港）](./README.zh-HK.md) · [日本語](./README.ja.md)

Fast Vue3 的 Java 後端，提供共用 `/api/v1` 契約。

後端使用 Java 21、Spring Boot 4、PostgreSQL 與 Redis。

[Documentation](https://tobe-fe-dalao.github.io/fast-vue3-site/zh-TW/server/) · [Configuration](https://tobe-fe-dalao.github.io/fast-vue3-site/zh-TW/server/guide/configuration) · [API contracts](https://tobe-fe-dalao.github.io/fast-vue3-site/zh-TW/server/api/contracts)

## 本機開發

```bash
cp .env.example .env
docker compose --profile app up -d --build
```

Java 21:

```bash
docker compose up -d
set -a
source .env
set +a
./mvnw spring-boot:run
```

- API: `http://localhost:8080/api/v1`
- Health: `http://localhost:8080/actuator/health`
- Swagger: `http://localhost:8080/swagger-ui.html` (development)
- Development only: `admin / admin123`

開發環境允許來自 `localhost` 和 `127.0.0.1` 的前端請求。

## 建置與測試

```bash
./mvnw test
./mvnw clean verify
```

`./mvnw test` 執行單元測試和 MVC 測試。`./mvnw clean verify` 也會執行靜態檢查，PostgreSQL 與 Redis 整合測試需要 Docker。

## Production

正式環境使用獨立 `compose.prod.yml`，不可與開發 Compose 合併。透過私有 `.env.prod` 或密鑰管理提供必要設定。JWT 隨機密鑰至少 32 位元組；初始化密碼至少 12 個字元，最多 72 個 UTF-8 位元組。CORS 僅接受明確的 HTTPS Origin。啟動拒絕開發 Profile、占位密鑰及示範適配器。

```bash
cp .env.prod.example .env.prod
# Supply required secrets and explicit HTTPS origins before running.
docker compose --env-file .env.prod -f compose.prod.yml up -d --build
```

Health 與 liveness/readiness 可匿名讀取，不顯示基礎設施細節。Readiness 檢查 PostgreSQL、Redis；liveness 僅檢查應用狀態。Metrics 與 Prometheus 需要 `audit:view`。正式 ECS JSON 日誌包含請求 ID、租戶/使用者與 HTTP 延遲，不記錄敏感標頭或請求本文。未設定 Trace 匯出，並非完整 OpenTelemetry 追蹤。

正式環境關閉示範儀表板、分析與入口網站靜態資料；示範付款回傳 503，且不寫訂單。真實金流、簽章回呼、帳務明細與付款冪等需要業務整合；現有流程不能收取真實款項。

## 執行限制與通知復原

- 鎖定等待預設 5 秒、SQL 15 秒、交易 20 秒，分別由 `DB_LOCK_TIMEOUT_MILLIS`、`DB_STATEMENT_TIMEOUT_SECONDS`、`DB_TRANSACTION_TIMEOUT_SECONDS` 設定；啟動時會檢查順序。交易逾時不等於整個 HTTP 請求的截止時間。
- 業務層與 Servlet 共用 `FILE_MAX_SIZE_BYTES`（10 MiB）；`FILE_MAX_REQUEST_SIZE_BYTES` 預設 11 MiB，至少多留 64 KiB 給 multipart。Tomcat 使用相同的有限請求預算讀完遭拒的上傳內容，讓預算內的超限上傳可完整回傳 413。缺少 `file` 回傳 400，超過限制回傳 413。
- ID 集合最多 1000 個，禁止 null 元素，重複角色授權會去重。文章最多 1000 段、每段 10000 字元，標籤最多 100 個、每個 64 字元。更新時省略集合保留原值，空陣列清空。
- 通知與業務交易一起寫入 PostgreSQL outbox，提交後立即嘗試投遞；背景預設每 5 秒處理 20 筆。通知與投遞確認在同一交易提交，透過資料列鎖協調多個執行個體。失敗從 5 秒指數退避，最長間隔 1 小時，預設 10 次後保留為 `FAILED`。可調整 `NOTIFICATION_BATCH_SIZE`、`NOTIFICATION_MAX_ATTEMPTS`、`NOTIFICATION_POLL_INTERVAL_MS`。
- 查閱 `sys_notification_outbox` 的 `status/attempts/last_error`；錯誤僅記錄例外類別。排除原因後，僅針對指定 UUID 的 `FAILED` 資料列設定 `status='PENDING', attempts=0, next_attempt_at=now(), last_error=NULL`。不要重播已投遞資料；依保存政策清理已完成紀錄，保留待處理紀錄。
- V12 新增租戶內有效分類名稱唯一索引。部署前執行 `SELECT tenant_id,name,count(*) FROM content_category WHERE NOT deleted GROUP BY tenant_id,name HAVING count(*) > 1;`，由業務方處理重複名稱；移轉遇到重複會失敗，不會自動改名或刪除。V13 新增通知 outbox。
- `clean verify` 對文章、分類、選單、限流及通知投遞服務逐類要求行覆蓋率 90%、分支 70%；部門服務為 85%/70%。其餘模組仍產生覆蓋率報告。

[Architecture and enterprise API](https://tobe-fe-dalao.github.io/fast-vue3-site/zh-TW/server/api/enterprise): thin Controller → Service → MyBatis Mapper; DTO/persistence boundaries, tenant isolation, resource ownership, service transactions, optimistic locking and durable command idempotency. Schema changes are append-only Flyway migrations. Shared API changes must include frontend clients, Nitro mock and tests. Do not commit credentials or generated files.
