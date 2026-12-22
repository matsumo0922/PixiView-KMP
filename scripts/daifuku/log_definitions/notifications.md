# Notifications
新着投稿・新着メッセージの通知と、通知の権限の案内に関するログ

## new_post_shown
新着投稿の定期確認で、新着投稿の通知を表示したときのログ。通知は投稿ごとに表示し、1 回の確認につき 1 回送る。通知の権限がなく 1 件も表示しなかったときは送らない

- post_count: !integer
  - 1 回の確認で表示した、投稿ごとの通知の件数

## new_post_tapped
新着投稿の通知をタップしてアプリを開いたときのログ

- post_count: !integer
  - タップした通知の新着投稿の件数。投稿ごとの通知（投稿詳細を開く）は 1、グループの親の通知（アプリを開く）は表示中の投稿ごとの通知の件数

## new_message_shown
新着メッセージの定期確認で、新着メッセージの通知を表示したときのログ。通知はメッセージごとに表示し、1 回の確認につき 1 回送る。通知の権限がなく 1 件も表示しなかったときは送らない

- message_count: !integer
  - 1 回の確認で表示した、メッセージごとの通知の件数

## new_message_tapped
新着メッセージの通知をタップしてアプリを開いたときのログ

- message_count: !integer
  - タップした通知の新着メッセージの件数。メッセージごとの通知は 1、グループの親の通知は表示中のメッセージごとの通知の件数

## permission_prompt_shown
案内の表示ごと。ダイアログとタブ・設定の訪問を単位とし、同じ訪問中の再構成、回転、スクロールによる再入場を除外。

- referrer: !string 100
  - 案内の種類（dialog、notify_tab、settings）

## permission_result
権限操作ごとに OS の回答または設定画面からの復帰時の実効状態を一度送る。要求のない再読は除外

- referrer: !string 100
  - 案内の種類（dialog、notify_tab、settings）
- is_success: !boolean
  - 通知が許可されたか

## permission_requested
OS ダイアログまたは設定画面を呼び出した操作ごと。再読のみの場合は除外。

- referrer: !string 100
  - dialog / notify_tab / settings
- type: !string 100
  - dialog / settings
