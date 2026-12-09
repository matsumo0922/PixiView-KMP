# Pop
FANBOX の Proof-of-Possession（PoP）に関するログです。API が PoP を求めて 403 を返したときに、アプリが行った鍵の登録か署名の検証、および WebView による予備手続きの結果を数えます

## attempted
PoP の手続きを 1 回行い、元のリクエストを再送したときのログ。手続きが失敗して再送しなかった場合も送る

- endpoint: !string 64
  - PoP を求められたリクエストの endpoint。post.info など
- required: !string 16
  - 最初の 403 が求めた PoP の種類。register（鍵の登録）、verify（署名の検証）
- key_state: !string 16
  - 手続きで使った鍵の状態。unused、loaded（保存済み）、created（新規）、recreated（作り直し）、unavailable（用意できなかった）
- steps: !string 100
  - 送った pop.* の手順と HTTP status を、送った順に並べたもの。challenge:200,register:200 など。拒否の応答が PoP の種類を求めた場合は verify:403/register のように添える。応答が無い手順の status は none
- is_csrf_refreshed: !boolean
  - CSRF token が空だったため、手続きの前に取り直したか
- failure: !string 32
  - 手続きを最後まで進められなかった理由。none、csrf_unavailable、challenge_missing、key_unavailable、network、timeout
- retry_status: !integer
  - 手続きの後に再送した元のリクエストの HTTP status。再送しなかったか、応答を受け取れなかった場合は 0
- minutes_since_last_pop_success: !integer
  - 端末に保存した「最後に PoP が成功した時刻」からの経過分。記録が無い場合は -1
- type: !string 16
  - 「最後に PoP が成功した時刻」からの経過区分（GA4 の登録済みディメンション `type` を共用する）。never、lt_1h、1h_6h、6h_24h、1d_7d、gt_7d
- is_forced: !boolean
  - 強制 pop の再ログインを完了したあと最初の PoP 試行かどうか（GA4 の登録済みディメンション `is_forced` を共用する）。通常ログインでは false

## force_relogin
投稿詳細でアプリ側の PoP 自動手続きが確定拒否されたときに、強制再ログインを発動またはループ防止で抑止したときのログ

- result: !string 16
  - 発動または抑止の区分（GA4 の登録済みディメンション `result` を共用する）。triggered、suppressed
- failure: !string 32
  - 発動・抑止の根拠になった失敗の区分（GA4 の登録済みディメンション `failure` を共用する）。key_unavailable、register_400、register_401、register_403、verify_400、verify_401、verify_403、other
- count: !integer
  - その端末で強制再ログインを発動した通算回数
- is_retry: !boolean
  - 2 回目以降の強制再ログインかどうか（GA4 の登録済みディメンション `is_retry` を共用する）。count >= 2 のとき true

## required_shown
PoP が要る 403 により、認証が必要である旨のエラー画面を表示したときのログ

- endpoint: !string 64
  - PoP を求められたリクエストの endpoint。post.info など
- required: !string 16
  - 403 が求めた PoP の種類。register（鍵の登録）、verify（署名の検証）

## fallback_completed
利用者がボタンから開いた WebView の PoP 予備手続きシートが閉じ、成功時は投稿を読み込み直したときのログ

- required: !string 16
  - 最初の 403 が求めた PoP の種類。register、verify
- outcome: !string 32
  - WebView の終了理由。returned、unexpected_page、closed、load_error、login_redirect
- pop_db: !string 16
  - WebView の indexedDB に fanbox_pop があるか。true、false、unknown
- steps: !string 100
  - WebView の中で観測した pop.* の手順と HTTP status。challenge:200,verify:200 など。無い場合は none
- last_path: !string 32
  - WebView が最後に表示した既知パス（先頭 1〜2 段、query なし）。none、/pop、/creators/find、/、/login、/logout、other
- cookie_changed: !boolean
  - WebView から戻した Cookie に変化があったか
- elapsed_s: !integer
  - WebView シートを開いてから閉じるまでにかかった秒数
- reload_status: !string 32
  - 成功後に投稿を読み込み直した結果。succeeded、pop_required、failed、none（読み込み直さなかった場合）
