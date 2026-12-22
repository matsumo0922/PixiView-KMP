# Creators

## follow
フォロー操作の成功または表示のロールバック完了ごと。楽観更新と取消を除外。

- type: !string 100
  - follow / unfollow
- is_success: !boolean
  - フォローまたは解除の API が成功したか。表示を戻した場合は false
- referrer: !string 100
  - 操作した画面の固定名（LibraryHome、PostDetail など）。履歴なしは unknown
