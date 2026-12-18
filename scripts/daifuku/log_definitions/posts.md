# Posts
投稿に関する捜査のログです。

## download
投稿のアイテムごとに受信失敗時または保存結果の確定時に 1 回送信するログ。中断したアイテムは送信しない。

- type: !string 2000
  - ダウンロードのタイプ (image or file)
- post_id: !string 2000
  - 投稿のID
- item_id: !string 2000
  - アイテムのID
- extension: !string 2000
  - ファイルの拡張子
- is_success: !boolean
  - 受信と保存の両方に成功した場合のみ true。iOS で同名の添付ファイルが既にあり保存できない場合も false。

## like
投稿にいいねをした際のログ

- post_id: !string 2000
  - 投稿のID

## comment
投稿にコメントをした際のログ

- post_id: !string 2000
  - 投稿のID
- parent_comment_id: !string 2000
  - 親コメントのID
- root_comment_id: !string 2000
  - ルートコメントのID
- comment: !string 2000
  - コメントの内容

## like_comment
コメントにいいねをした際のログ

- post_id: !string 2000
  - 投稿のID
- comment_id: !string 2000
  - コメントのID

## delete_comment
コメントを削除した際のログ

- post_id: !string 2000
  - 投稿のID
- comment_id: !string 2000
  - コメントのID