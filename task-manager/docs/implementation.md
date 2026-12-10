# タスク管理アプリの構成と設定

静的画面は `app/frontend/`、APIは [Lambda関数](../app/backend/lambda_function.py)にあります。CloudFrontはOACで非公開S3から画面を配信します。画面はCognitoから受け取ったアクセストークンを使って、API GatewayのHTTP APIを呼び出します。

| 層 | 実装・設定内容 |
| --- | --- |
| ブラウザ | `app/frontend/app.js` の `CLOUDFRONT_ORIGIN` を自分のオリジンに合わせます。AWSに接続する場合は、画面のフォームにCognitoドメイン、アプリクライアントID、HTTP APIのURLを入力します。 |
| Cognito | 認可コードフローとPKCEを使用します。コールバックURL・ログアウトURLは、末尾の `/` まで画面のオリジンに合わせます。 |
| API Gateway | HTTP APIの全4ルートにJWTオーソライザーと `openid` スコープを設定します。CORSで利用する画面のオリジンと許可ヘッダーを指定します。 |
| Lambda・DynamoDB | イベント内の検証済み `sub` からパーティションキー（PK）を組み立てます。環境変数 `TABLE_NAME` で指定したDynamoDBテーブルに文字列型のPKとSKを用意し、Lambdaの実行ロールからアクセスします。 |

## 認証・認可とIAMの境界

Cognitoがユーザーを認証し、API GatewayのJWTオーソライザーがアクセストークンの署名、発行者、対象、有効期限、ルートのスコープを検証します。

Lambdaは、API Gatewayで検証されたクレームの `sub`、`token_use=access`、`openid` を確認して、本人のパーティションキーを生成します。

DynamoDBでは、ユーザー識別子をPK、タスク識別子をSKとする複合主キーを使用します。ユーザー別の一覧取得には `Query` を使用し、更新・削除では複合主キーと存在条件を使用します。

IAM実行ロールは、LambdaからDynamoDBやCloudWatch Logsへのアクセスを制御します。DynamoDBへのアクセスにはテーブル用のIAMポリシーを使用し、ログ送信には `AWSLambdaBasicExecutionRole` を使用しました。

## フロントエンドのローカル確認方法

フロントエンドのHTMLをローカル環境で表示する場合は、`app/frontend/` を作業ディレクトリとして以下のコマンドを実行します。

```bash
python3 -m http.server 3000 --bind 127.0.0.1
```

ブラウザから `http://localhost:3000/` を開きます。

認証やタスクのデータ操作には、上記のAWS構成が必要です。

AWS環境での検証結果は[アプリ概要](../README.md#検証結果)にまとめています。
