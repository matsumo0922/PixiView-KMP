# Posts
投稿に関する捜査のログです。

## viewed
表示可能になった確定ページごと。詳細 entry 内で直近と一致する再描画と先読み、移動中を除外。別ページ経由の再訪は再計上。

- post_id: !string 100
  - 対象投稿のID
- referrer: !string 100
  - 遷移元または表示契機の画面。投稿表示は直前の固定画面名、通知指定先は notification、履歴なしは unknown
- type: !string 100
  - article / image / file / text / html / video / unknown
- result: !string 100
  - viewable / restricted

## like
いいねの API 終端ごと。内部再試行、取消と未確定のタップを除外。

- post_id: !string 100
  - 対象投稿のID
- is_success: !boolean
  - 操作がイベント固有の成功条件を満たすか
- referrer: !string 100
  - 遷移元または表示契機の画面。投稿表示は直前の固定画面名、通知指定先は notification、履歴なしは unknown。操作では開始画面の固定名

## like_comment
コメントのいいねの API 終端ごと。内部再試行、取消と未確定のタップを除外。

- post_id: !string 100
  - 対象投稿のID
- comment_id: !string 100
  - 対象コメントのID
- is_success: !boolean
  - 操作がイベント固有の成功条件を満たすか
- referrer: !string 100
  - 遷移元または表示契機の画面。投稿表示は直前の固定画面名、通知指定先は notification、履歴なしは unknown。操作では開始画面の固定名

## comment
コメント投稿の API 終端ごと。内部再試行、取消と未確定のタップを除外。

- post_id: !string 100
  - 対象投稿のID
- parent_comment_id: !string 100
  - 返信先コメントのID
- root_comment_id: !string 100
  - スレッドの先頭コメントID
- is_success: !boolean
  - 操作がイベント固有の成功条件を満たすか
- referrer: !string 100
  - 遷移元または表示契機の画面。投稿表示は直前の固定画面名、通知指定先は notification、履歴なしは unknown。操作では開始画面の固定名

## delete_comment
コメント削除の API 終端ごと。内部再試行、取消と未確定のタップを除外。

- post_id: !string 100
  - 対象投稿のID
- comment_id: !string 100
  - 対象コメントのID
- is_success: !boolean
  - 操作がイベント固有の成功条件を満たすか
- referrer: !string 100
  - 遷移元または表示契機の画面。投稿表示は直前の固定画面名、通知指定先は notification、履歴なしは unknown。操作では開始画面の固定名

## bookmark
保存の確定または失敗ごと。同じ状態への保存と取消を除外。

- post_id: !string 100
  - 対象投稿のID
- type: !string 100
  - add / remove
- is_success: !boolean
  - 操作がイベント固有の成功条件を満たすか
- referrer: !string 100
  - 遷移元または表示契機の画面。投稿表示は直前の固定画面名、通知指定先は notification、履歴なしは unknown。操作では開始画面の固定名

## download
item ごとの受信失敗または保存結果確定時。中断中の item と操作の合計を除外。

- type: !string 100
  - image / file
- post_id: !string 100
  - 対象投稿のID
- extension: !string 100
  - 保存対象の拡張子
- is_success: !boolean
  - 操作がイベント固有の成功条件を満たすか

## download_requested
待機列で受理した操作ごと。空の選択と再投入を除外。

- source: !string 100
  - creator_bulk / post_detail / image_viewer
- type: !string 100
  - image / file / whole_post
- request_count: !integer
  - 操作で受理した request 数
- operation_id: !string 100
  - 保存操作ごとのランダム値。終了後は再利用しない

## download_finished
操作内の全 request が終了したときに一度。期限切れによる再投入は除外し、最終試行だけを集計。開始前の取消も終端。

- source: !string 100
  - creator_bulk / post_detail / image_viewer
- result: !string 100
  - 成功と失敗・中断・取消の混在は partial、成功のみ success。成功なしは failed（投稿解決失敗を含む）、interrupted、cancelled、empty の順に優先。
- success_count: !integer
  - 最終保存成功 item 数
- failure_count: !integer
  - 最終失敗 item 数
- elapsed_s: !integer
  - WebViewでのPoP完了までの秒数。保存受付から全 request 終端までの秒数
- operation_id: !string 100
  - 保存操作ごとのランダム値。終了後は再利用しない
