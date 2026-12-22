# Reviews
アプリのレビューに関するログ

## request_review
Android の Google Play のアプリ内レビューで requestReviewFlow の結果が返ったときのログ。成功したときだけ launchReviewFlow に進む

- is_success: !boolean
  - requestReviewFlow が成功し、ReviewInfo を取得できたか

## try_request_review
Android と iOS でレビュー依頼の対象を判定したときのログ。iOS では表示や完了を観測できないため、このイベントだけを送る。ダウンロード予約が空から空でない状態に変わったときに 1 回送る

- is_eligible: !boolean
  - 起動回数が 3 回以上か。API の呼び出しや表示の成否は表さない

## flow_completed
Android の launchReviewFlow 終端ごと。事前取得の失敗や未終了を除外。投稿の有無は表さない。

- result: !string 100
  - success / failed
