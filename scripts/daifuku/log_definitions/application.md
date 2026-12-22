# Application
アプリケーション全般のログです。

## close
アプリを閉じたときのログ

- stay_time: !bigint
  - アプリを開いていた時間 (秒)

## open
前面化ごとに開始時の契機を固定。初期化前に停止した場合と前面中のタップを除外。

- trigger: !string 100
  - normal / notification / deep_link（Android のみ）のうち通知を優先
