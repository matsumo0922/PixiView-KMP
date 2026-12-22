# Application
アプリケーション全般のログです。

## close
前面期間の終了ごとに一度。開始未送信の場合と Android の構成変更では送信しない。滞在時間には回転前の期間も含める。

- stay_time: !bigint
  - アプリを開いていた時間 (秒)

## open
前面化ごとに開始時の契機を固定。初期化前に停止した場合と前面中のタップを除外。Android の構成変更では送信しない。

- trigger: !string 100
  - normal / notification / deep_link（Android のみ）のうち通知を優先
