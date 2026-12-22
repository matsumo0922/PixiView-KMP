# Billing
アプリ内購入に関するログです

## paywall_shown
Plus 課金画面を開き、プランの取得が終わったときのログ。課金画面を 1 回開くごとに 1 回送る

- referrer: !string 100
  - 課金画面を開いた入口。BillingReferrer の値（drawer、onboarding など）
- initial_plan: !string 100
  - 初期選択のプラン（monthly、annual）
- is_plan_loaded: !boolean
  - プランを取得できたか。false のときは購入できないエラー画面を表示している
- is_trial_offered: !boolean
  - 取得したプランのどれかに無料トライアルが付いていたか。プランを取得できなかったときは false
- days_since_first_launch: !integer
  - 初回起動から課金画面を開くまでの経過日数（切り捨て）。初回起動の日時が未記録なら -1
- offering_id: !string 100
  - 課金画面に表示した RevenueCat の Offering の識別子。プランを取得できなかったときは空文字
- is_intro_offer_period: !boolean
  - 初月割引などの導入価格のオファーを、提示の期間内として表示していたか。導入価格のオファーがない Offering では false
- intro_offer_cycle: !integer
  - 初回起動から何回目の提示の周期か（10 日ごとの区切り、最初の周期を 1 とする）。導入価格のオファーがない Offering と、初回起動の日時が未記録のときは -1

## paywall_plan_selected
課金画面でプランを選び直したときのログ。選択中と同じプランを選んだときは送らない

- referrer: !string 100
  - 課金画面を開いた入口
- plan: !string 100
  - 選び直した後のプラン（monthly、annual）

## purchase_started
購入ボタンを押し、ストアの購入処理を開始したときのログ。購入処理の完了までは次の購入を開始しない

- referrer: !string 100
  - 課金画面を開いた入口
- plan: !string 100
  - 購入しようとしたプラン（monthly、annual）
- has_trial: !boolean
  - 無料トライアル付きのプランか
- offering_id: !string 100
  - 購入したプランを表示した RevenueCat の Offering の識別子。プランを取得できなかったときは空文字
- is_intro_offer_period: !boolean
  - 購入ボタンを押した時点で、課金画面が導入価格のオファーを提示の期間内として表示していたか。購入するプラン（年額など）に導入価格がなくても、期間内なら true。導入価格のオファーがない Offering では false
- intro_offer_cycle: !integer
  - 初回起動から何回目の提示の周期か（10 日ごとの区切り、最初の周期を 1 とする）。導入価格のオファーがない Offering と、初回起動の日時が未記録のときは -1

## purchase_succeeded
購入が成立し、Plus が有効になったときのログ

- referrer: !string 100
  - 課金画面を開いた入口
- plan: !string 100
  - 購入したプラン（monthly、annual）
- has_trial: !boolean
  - 無料トライアル付きのプランか
- offering_id: !string 100
  - 購入したプランを表示した RevenueCat の Offering の識別子。プランを取得できなかったときは空文字
- is_intro_offer_period: !boolean
  - 購入ボタンを押した時点で、課金画面が導入価格のオファーを提示の期間内として表示していたか。購入するプラン（年額など）に導入価格がなくても、期間内なら true。導入価格のオファーがない Offering では false
- intro_offer_cycle: !integer
  - 初回起動から何回目の提示の周期か（10 日ごとの区切り、最初の周期を 1 とする）。導入価格のオファーがない Offering と、初回起動の日時が未記録のときは -1

## purchase_cancelled
ユーザーがストアの購入画面で購入をキャンセルしたときのログ

- referrer: !string 100
  - 課金画面を開いた入口
- plan: !string 100
  - 購入しようとしたプラン（monthly、annual）

## purchase_failed
キャンセル以外の理由で購入が成立しなかったときのログ

- referrer: !string 100
  - 課金画面を開いた入口
- plan: !string 100
  - 購入しようとしたプラン（monthly、annual）
- error_type: !string 100
  - 失敗の種別。RevenueCat の PurchasesErrorCode の名前（StoreProblemError など）、または product_not_found（プランの商品情報がない）、entitlement_inactive（購入後も Plus が有効にならない）、unknown（それ以外の例外）

## paywall_dismissed
購入が成立しないまま課金画面を閉じたときのログ。購入が成立したときは送らない

- referrer: !string 100
  - 課金画面を開いた入口
- last_purchase_result: !string 100
  - 閉じる前の最後の購入の結果。none（購入を開始していない）、pending（結果が出る前に閉じた）、cancelled、failed、restored（購入の復元で Plus が有効になった）

## retention_prompt_shown
解約抑止シートの表示確定時に entry ごとに一度。遷移要求、再描画、回転を除外。

- plan_type: !string 100
  - RevenueCat から判定した契約プラン
- unsubscribe_detected_at_millis: !bigint?
  - RevenueCat が解約予約を検知した日時（ミリ秒）
- is_annual_offer_shown: !boolean
  - 年額プランへの変更導線を表示したかどうか

## retention_prompt_annual_clicked
リテンション UI で年額プランへの変更導線を選択したときのログ

## retention_prompt_manage_clicked
リテンション UI で購読管理導線を選択したときのログ

## retention_prompt_dismissed
リテンション UI を閉じたときのログ

- reason: !string 100
  - UI を閉じた操作

## restore_result
復元の SDK 呼出結果が確定した試行ごと。未確定の離脱は除外。

- referrer: !string 100
  - 課金画面の流入元
- result: !string 100
  - restored / inactive / failed
