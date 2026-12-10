# レシピWebアプリの検証結果と検査コード

ローカル環境とAWS環境で実施した構成検査・動作検証の代表的な結果と、検査方法を紹介します。

AWSリソースの設定確認、合成データによる検査ロジックの確認、実際のHTTP通信・ログによる動作検証を区別して実施しました。

## 検証結果

| 検証対象 | 主な確認内容 | 検査結果 |
| --- | --- | --- |
| ローカル機能試験 | 一覧・検索・詳細、ページング、下書き非表示 | 自動検査（smoke）20/20、Chromeによる手動画面確認9/9 |
| ローカルの管理・永続性試験 | レシピ登録・公開・非公開、停止・再開後のデータ保持、論理データ比較、HTTP 404・405 | 正常動作を確認 |
| ECRイメージ照合 | ローカルイメージとECRのmanifest・configの一致 | 43/43 PASS |
| ECS単発タスク・DB初期化 | タスク定義、起動処理、終了コード、初回権限解除、Flyway V1・V2適用 | 統合192/192 PASS、合成5/5 PASS |
| ALB・ECS Service | Service設定、デプロイ、実行タスク、ENI、ALBターゲットなどの構成整合 | 統合284/284 PASS、合成10/10 PASS |
| AWS上の正常系 | ALB経由のHTTP 200、公開レシピ8件、稼働タスクとのログ相関 | HTTP検査28/28 PASS、合成10/10 PASS |
| 外部アクセス制御の構成検査 | SG、ルート、ENI、公開設定、ターゲットグループなどの設定照合 | 構成検査167/167 PASS |
| リソースの停止状態 | ECS Service停止、ターゲット登録なし、RDS停止、ALB・NAT Gatewayの削除状態などの照合 | 2026年12月8日の復旧前確認50/50 PASS |

検査件数は各工程で取得した結果であり、重複する確認項目があります。合成データ、構成検査、実機での動作検証はそれぞれ異なる観点として記録しています。

## 構築・検査時の障害調査

| 事象 | 切り分けと再確認 |
| --- | --- |
| ECRのconfig digest検査が失敗 | pushは成功していた。Dockerが表示したIDとECR manifest内のconfig digestの直接比較をやめ、保存イメージの対象プラットフォームのmanifestとconfigを取り出して、対応するECR値との一致を確認 |
| 初回DBタスクがWebとして起動 | コンソールで指定コマンドを削除すると空のコマンドで上書きされ、Jarが引数なしで起動した。停止時は143（SIGTERM）。`bootstrap` を維持して再実行し終了0、別の `migrate` でV1・V2の適用を確認 |
| WebはHealthyでもServiceの配置候補が不適切 | 設定照合でApp A／DB Aを検出し、App A／App Bへ修正。Public IP無効と正しいTG登録も再確認 |
| 現行デプロイの取得検査が失敗 | ECSの応答に `currentServiceDeployment` がなく検査失敗。現行Service revisionと履歴を突き合わせ、対応先が一意で成功済みの場合に通過する方式へ修正。合成データと実機の読み取り結果で再確認 |

## 外部接続制限の検証

ALBのセキュリティグループに設定した許可IPv4アドレス、ルートテーブル、ENI、ターゲットグループなどを設計内容と照合しました。

続いて、許可対象外と判定した回線からWindowsとWSLの両方で接続を試みました。TCP接続成立後にHTTP応答がタイムアウトする事象を観測したため、ALBのメトリクスとECSタスクのログを確認しました。

確認した情報をもとに、接続元のネットワーク環境とAWSへの通信経路に着目して調査を進めました。

今後は独立した回線での再検証を行い、必要に応じてVPC Flow LogsやALBアクセスログなどを活用し、接続元・通信経路・AWS側の観測情報を照合する予定です。

## ECRとローカル保存データの照合

OCIインデックスから対象プラットフォームのmanifest記述子に到達できることを確認し、ECRで取得したmanifestの生データとローカルのバイト列を比較しました。続いて同じconfig digestを参照すること、およびconfig内のOS・アーキテクチャを確認しました。入力はローカル保存アーカイブとECRから応答されたmanifestです。Dockerの表示IDの意味が保存方式で変わっても誤って照合しないよう、同じmanifest層とconfig層を比較します。次は当時のECR照合用Python検査の判定部分です。

```python
c.check("local_manifest_referenced",bool(matches))
lm=blob(archive,d)
c.check("local_manifest_bytes_match",lm==raw.encode("utf-8"))
lc=json.loads(lm)
cd=lc["config"]["digest"]
c.check("config_digest_match",cd==manifest["config"]["digest"])
config=blob(archive,cd)
cfg=json.loads(config)
c.check("config_platform",cfg["os"]=="linux" and cfg["architecture"]=="amd64")
```

## ECS Serviceのデプロイ特定

[当時の判定関数](../tests/c6_deployment_resolution.py)は、現行revisionに対応するデプロイを履歴から一意に選びます。入力はService・現行revision・デプロイ履歴です。ServiceやClusterの不一致、履歴のページ未取得、候補の重複を検出し、単に過去の成功を採用する誤判定を避けます。fixtureはこの判定ロジックを検証する合成データです。

## HTTP応答とCloudWatch Logsの相関

応答の `X-Request-Id` を取得し、対象タスクのログから対応行を照合しました。対象ログは稼働タスクを特定してから取得し、同じIDとHTTP 200、INFO、リリース、非負の処理時間を確認します。次は当時のHTTP検査用Pythonコードのログ行判定部分です。HTTPの正常応答と対象タスクの確認は、呼び出し側で別に行っています。

```python
def log_ok(d, rid):
    return (isinstance(d,dict) and d.get("message") == "http_request"
            and d.get("requestId") == rid and d.get("status") == 200
            and d.get("level") == "INFO" and d.get("release") == "0.1.0"
            and type(d.get("durationMs")) is int and d["durationMs"] >= 0)
```

[アプリ概要へ戻る](../README.md)
