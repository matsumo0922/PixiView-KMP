# Posts
投稿に関する捜査のログです。

## download
投稿のアイテムごとに受信失敗時または保存結果の確定時に 1 回送信するログ。中断したアイテムは送信しない。

- type: !string 100
  - ダウンロードのタイプ (image or file)
- post_id: !string 100
  - 投稿のID
- item_id: !string 100
  - アイテムのID
- extension: !string 100
  - ファイルの拡張子
- is_success: !boolean
  - 受信と保存の両方に成功した場合のみ true。iOS で同名の添付ファイルが既にあり保存できない場合も false。

## like
投稿にいいねをした際のログ

- post_id: !string 100
  - 投稿のID

## comment
投稿にコメントをした際のログ

- post_id: !string 100
  - 投稿のID
- parent_comment_id: !string 100
  - 親コメントのID
- root_comment_id: !string 100
  - ルートコメントのID

## like_comment
コメントにいいねをした際のログ

- post_id: !string 100
  - 投稿のID
- comment_id: !string 100
  - コメントのID

## delete_comment
コメントを削除した際のログ

- post_id: !string 100
  - 投稿のID
- comment_id: !string 100
  - コメントのID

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
