# Creators

## follow
フォロー操作の成功または表示のロールバック完了ごと。楽観更新と取消を除外。

- type: !string 100
  - follow / unfollow
- is_success: !boolean
  - 操作がイベント固有の成功条件を満たすか
- referrer: !string 100
  - 遷移元または表示契機の画面。投稿表示は直前の固定画面名、通知指定先は notification、履歴なしは unknown。操作では開始画面の固定名
