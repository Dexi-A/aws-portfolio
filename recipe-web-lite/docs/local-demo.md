# ローカルでの確認手順

ローカルで検証した構成の技術資料です。Docker Engine、Docker Compose、Python 3、外部配布元へのネットワーク接続を前提とし、専用のPostgreSQLデータボリュームにサンプルデータを投入します。Composeの対象プラットフォームは `linux/amd64` です。Webアプリケーションのコンテナ側のポート8080を、Dockerホストの `127.0.0.1:8080` に限定して公開します。イメージの取得・ビルドにはパッケージレジストリとRDS CA公開配布先への接続が必要です。AWSアカウントは不要です。Dockerfileのベースイメージはdigestで固定し、CAは指定の公開URLから取得します。

`recipe-web-lite/` で `.env.example` を参考に `.env` を作り、管理者・所有者・閲覧者ごとに異なるローカル用パスワードを設定します。以下のコマンドはファイルがなければ3つの値を生成し、すでに存在する場合は停止します。

```bash
umask 077
python3 - <<'PY'
from secrets import token_hex

with open('.env', 'x', encoding='utf-8') as env:
    for role in ('ADMIN', 'OWNER', 'READER'):
        env.write(f'DB_{role}_PASSWORD={token_hex(24)}\n')
PY
```

初回にビルドし、DB起動、ロール作成、マイグレーションを順に実施します。以下は空の専用ボリュームを使うデモ環境向けです。処理が失敗した場合は、次へ進む前に該当するコマンドの出力を確認してください。

```bash
docker compose build app
docker compose up -d --wait db
docker compose run --rm bootstrap
docker compose run --rm migrate
docker compose up -d app
```

appを起動したら、ループバックの `http://127.0.0.1:8080/health/ready` がHTTP 200になることを確認します。同じループバックの `/` で一覧、検索、詳細を確認し、`python3 tests/smoke.py` では初期データでの検索、ページング、下書き非表示などを検査できます。PostgreSQLのホスト側ポート公開はありません。`bootstrap` と `migrate` は明示実行する管理処理です。ローカルでの再開は保存済みボリュームと同じ `.env` を使い、`docker compose up -d --wait db` → `docker compose up -d app` の順で起動します。日常の再開に `bootstrap` と `migrate` は含めません。

`ops` プロファイルの管理サービスに用意された既定の `manage` は意図的に終了コード2になるガードです。管理操作では `upsert`、`publish`、`unpublish` のいずれか1つを起動引数に指定し、対象の `RECIPE_ID` を環境変数で渡します。`upsert` ではレシピ名、分類、時間、材料、手順の各環境変数も指定します。登録・編集は保存データを変更し、公開・非公開は一覧と詳細に表示されるデータを変えます。

`docker compose stop app db` はコンテナを停止してDBボリュームを保持します。ボリュームを削除すると保存したレシピやDBロールも失われます。

[アプリ概要へ戻る](../README.md)
