# fast-vue3-server

[English](./README.md) · [简体中文](./README.zh-CN.md) · [繁體中文（台灣）](./README.zh-TW.md) · [繁體中文（香港）](./README.zh-HK.md) · [日本語](./README.ja.md)

Fast Vue3 の Java バックエンド。共有 `/api/v1` 契約を提供します。

API は Java 21 と Spring Boot 4 で動作し、PostgreSQL と Redis を使用します。

[Documentation](https://tobe-fe-dalao.github.io/fast-vue3-site/ja/server/) · [Configuration](https://tobe-fe-dalao.github.io/fast-vue3-site/ja/server/guide/configuration) · [API contracts](https://tobe-fe-dalao.github.io/fast-vue3-site/ja/server/api/contracts)

## ローカル開発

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

開発時は `localhost` と `127.0.0.1` のフロントエンドからアクセスできます。

## ビルドとテスト

```bash
./mvnw test
./mvnw clean verify
```

`./mvnw test` は単体テストと MVC テストを実行します。`./mvnw clean verify` は静的解析も実行し、PostgreSQL と Redis の統合テストに Docker が必要です。

## Production

本番は独立した `compose.prod.yml` を使用し、開発 Compose と統合しないでください。秘密の `.env.prod` またはシークレット管理で必須設定を渡します。JWT のランダム鍵は32バイト以上、初期パスワードは12文字以上かつ UTF-8 で72バイト以下にします。CORS は明示した HTTPS Origin のみ許可します。開発 Profile、仮の鍵、デモアダプターは起動時に拒否されます。

```bash
cp .env.prod.example .env.prod
# Supply required secrets and explicit HTTPS origins before running.
docker compose --env-file .env.prod -f compose.prod.yml up -d --build
```

Health と liveness/readiness は匿名で読めますが、インフラの詳細は非公開です。Readiness は PostgreSQL と Redis、liveness はアプリ状態のみを確認します。Metrics と Prometheus には `audit:view` が必要です。本番 ECS JSON ログにはリクエスト ID、テナント/ユーザー、HTTP 遅延を含め、秘密ヘッダーや本文は記録しません。Trace 出力は未設定であり、完全な OpenTelemetry トレースではありません。

本番ではデモのダッシュボード、分析、ポータル固定データを無効化します。デモ決済は注文を保存せず503を返します。実決済事業者、署名付きコールバック、台帳と決済冪等性は業務連携が必要で、現在の処理で実際の資金を受け取ることはできません。

## 実行時の制限と通知の復旧

- ロック待機は 5 秒、SQL は 15 秒、トランザクションは 20 秒が既定値です。`DB_LOCK_TIMEOUT_MILLIS`、`DB_STATEMENT_TIMEOUT_SECONDS`、`DB_TRANSACTION_TIMEOUT_SECONDS` で変更し、起動時に大小関係を検証します。トランザクションのタイムアウトは HTTP リクエスト全体の期限ではありません。
- ストレージと Servlet は `FILE_MAX_SIZE_BYTES`（10 MiB）を共有します。`FILE_MAX_REQUEST_SIZE_BYTES` は既定で 11 MiB、multipart 用に最低 64 KiB の余裕が必要です。Tomcat も同じ有限サイズまで拒否したアップロードの残りを読み取り、その範囲内ではクライアントが 413 応答を受信できます。`file` の欠落は 400、サイズ超過は 413 を返します。
- ID 配列は null 要素を除く最大 1000 件で、重複するロール権限 ID は統合します。記事は最大 1000 段落、各 10000 文字、タグは最大 100 件、各 64 文字です。更新時の配列省略は値を保持し、空配列は消去します。
- 通知は業務トランザクション内で PostgreSQL outbox に保存し、コミット直後に配信を試みます。バックグラウンド処理は既定で 5 秒ごとに 20 件です。通知の保存と配信確認を同一トランザクションで行い、行ロックで複数インスタンスを調整します。失敗時は 5 秒から最大 1 時間まで指数バックオフし、既定で 10 回後に `FAILED` として保持します。`NOTIFICATION_BATCH_SIZE`、`NOTIFICATION_MAX_ATTEMPTS`、`NOTIFICATION_POLL_INTERVAL_MS` で調整できます。
- `sys_notification_outbox` の `status/attempts/last_error` を確認します。エラーには例外クラス名だけを保存します。原因を解消したら、対象 UUID の `FAILED` 行だけを `status='PENDING', attempts=0, next_attempt_at=now(), last_error=NULL` に更新します。配信済みの行は再送しません。保存方針に従って完了履歴を削除し、未完了行は保持してください。
- V12 はテナント内の有効なカテゴリ名に一意索引を追加します。適用前に `SELECT tenant_id,name,count(*) FROM content_category WHERE NOT deleted GROUP BY tenant_id,name HAVING count(*) > 1;` で重複を確認し、業務担当者と解消してください。重複があれば移行は失敗し、名前変更やデータ削除は行いません。V13 は通知 outbox を追加します。
- `clean verify` は記事、カテゴリ、メニュー、レート制限、通知配信の各サービスクラスに行 90%・分岐 70%、部門サービスに行 85%・分岐 70% のカバレッジを要求します。他のモジュールもレポート対象です。

[Architecture and enterprise API](https://tobe-fe-dalao.github.io/fast-vue3-site/ja/server/api/enterprise): thin Controller → Service → MyBatis Mapper; DTO/persistence boundaries, tenant isolation, resource ownership, service transactions, optimistic locking and durable command idempotency. Schema changes are append-only Flyway migrations. Shared API changes must include frontend clients, Nitro mock and tests. Do not commit credentials or generated files.
