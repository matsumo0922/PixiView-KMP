# Posts
投稿に関する捜査のログです。

## viewed
表示可能になった確定ページごと。詳細 entry 内で直近と一致する再描画と先読み、移動中を除外。別ページ経由の再訪は再計上。

- post_id: !string 100
  - 対象投稿のID
- referrer: !string 100
  - 初回は遷移元の固定名、通知指定先の初回は notification、ページ移動は PostDetail、履歴なしは unknown
- type: !string 100
  - article / image / file / text / html / video / unknown
- result: !string 100
  - viewable / restricted

## like
いいねの API 終端ごと。内部再試行、取消と未確定のタップを除外。

- post_id: !string 100
  - 対象投稿のID
- is_success: !boolean
  - 投稿へのいいねの API が成功したか
- referrer: !string 100
  - 操作した画面の固定名（LibraryHome、PostDetail など）。履歴なしは unknown

## like_comment
コメントのいいねの API 終端ごと。内部再試行、取消と未確定のタップを除外。

- post_id: !string 100
  - 対象投稿のID
- comment_id: !string 100
  - 対象コメントのID
- is_success: !boolean
  - コメントへのいいねの API が成功したか
- referrer: !string 100
  - 操作した画面の固定名（LibraryHome、PostDetail など）。履歴なしは unknown

## comment
コメント投稿の API 終端ごと。内部再試行、取消と未確定のタップを除外。

- post_id: !string 100
  - 対象投稿のID
- parent_comment_id: !string 100
  - 返信先コメントのID
- root_comment_id: !string 100
  - スレッドの先頭コメントID
- is_success: !boolean
  - コメントの投稿 API が成功したか
- referrer: !string 100
  - 操作した画面の固定名（LibraryHome、PostDetail など）。履歴なしは unknown

## delete_comment
コメント削除の API 終端ごと。内部再試行、取消と未確定のタップを除外。

- post_id: !string 100
  - 対象投稿のID
- comment_id: !string 100
  - 対象コメントのID
- is_success: !boolean
  - コメントの削除 API が成功したか
- referrer: !string 100
  - 操作した画面の固定名（LibraryHome、PostDetail など）。履歴なしは unknown

## bookmark
保存の確定または失敗ごと。同じ状態への保存と取消を除外。

- post_id: !string 100
  - 対象投稿のID
- type: !string 100
  - add / remove
- is_success: !boolean
  - ブックマークの追加または削除を保存できたか
- referrer: !string 100
  - 操作した画面の固定名（LibraryHome、PostDetail など）。履歴なしは unknown

## download
item ごとの受信失敗または保存結果確定時。中断中の item と操作の合計を除外。

- type: !string 100
  - image / file
- post_id: !string 100
  - 対象投稿のID
- extension: !string 100
  - 保存対象の拡張子
- is_success: !boolean
  - 受信と保存の両方に成功したか。同名衝突で保存できない場合も false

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
  - 保存受付から全 request 終端までの秒数
- operation_id: !string 100
  - 保存操作ごとのランダム値。終了後は再利用しない
