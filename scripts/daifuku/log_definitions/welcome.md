# Welcome
アプリのウェルカムスクリーンに関するログ

## logged_out
ログアウトしたときのログ

## login_checked
ログイン画面で、ログインできたかを確かめたときのログ

- method: !string 100
  - ログインの方法。web は WebView、session_id は FANBOXSESSID の直接入力
- trigger: !string 100
  - 確かめた契機。redirect は戻り先の URL を開いたとき、fanbox_page はそれ以外の FANBOX のページを開いたとき、pop_blocked は /pop への遷移を抑止したとき、help はヘルプからログインを押したとき、input は FANBOXSESSID を入力したとき
- result: !string 100
  - 確かめた結果。logged_in / logged_out / session_unreadable / unverified のいずれか
- error_kind: !string 100
  - 確かめられなかった理由（FanboxErrorKind の名前）。確かめられた場合は空文字

## web_login_closed
WebView の表示期間が終了したときに一度。閲覧中のページ移動は除外。

- last_host: !string 100
  - 最後の許可ホストの固定ラベル。未知と未読込は other
- is_logged_in: !boolean
  - ログインできたかどうか
- is_forced: !boolean
  - 強制 pop オプション付きで開いたログイン画面だったか
- pop_detected: !boolean
  - ログイン画面の中で /pop への遷移を検知したか

## web_login_pop_detected
通常ログインと強制再ログインの WebView で /pop への遷移を検知し、アプリの鍵で確認するために停止したときのログ

- source: !string 100
  - 検知した箇所。interceptor は RequestInterceptor、url_observer は URL 監視
- mode: !string 100
  - /pop の URL に付いていた mode クエリ。register、verify、none、other
- is_forced: !boolean
  - 強制 pop オプションが立っていたか
- has_app_key: !boolean
  - アプリの鍵ストアに PoP の鍵が保存されているか

## login_pop_probe
ログイン画面でアプリ側の PoP 手続き（performPop）を試した結果のログ

- result: !string 100
  - 判定区分。accepted、rejected、indeterminate
- steps: !string 100
  - 送った pop.* の手順と HTTP status。challenge:200,register:200 など
- error_code: !string 100
  - 最後の鍵ステップの error 値。無い場合は none
- key_state: !string 100
  - 手続きで使った鍵の状態。unused、loaded、created、recreated、unavailable、unknown
- failure: !string 100
  - 失敗理由。none、csrf_unavailable、challenge_missing、key_unavailable、network、timeout、exception
- elapsed_ms: !bigint
  - 試行にかかったミリ秒

## login_pop_web_completed
ログイン画面の WebView で /pop を通したあとにログイン確認が終わったときのログ

- reason: !string 100
  - WebView の /pop を通した理由。アプリ側の事前試行が拒否された場合に rejected を送る
- steps: !string 100
  - WebView 内で観測した pop.* の手順と HTTP status。無い場合は none
- error_code: !string 100
  - WebView 内で観測した最後の鍵ステップの error 値。無い場合は none
- last_path: !string 100
  - 完了直前の既知パス（先頭 1〜2 段、query なし）
- pop_db: !string 100
  - WebView の indexedDB に fanbox_pop があるか。true、false、unknown
- elapsed_s: !integer
  - /pop を通してから完了までにかかった秒数
- login_result: !string 100
  - ログイン確認の結果。logged_in、logged_out、session_unreadable、unverified

## terms_accepted
規約同意を確定した操作ごと。表示や再描画では送信しない。

## login_started
Web への進入または手入力確定ごと。試行中の再描画、入力欄表示と保存済みの認証確認を除外。

- method: !string 100
  - ログイン方法。web / session_id
- is_forced: !boolean
  - 強制PoPログインまたはその直後の初回試行か。ログイン試行の開始時に固定

## login_finished
試行の最初の終端だけ。手入力の保存・確認結果、Web の保存成功または明示離脱が対象。継続中の失敗と再構成を除外。

- method: !string 100
  - ログイン方法。web / session_id
- is_forced: !boolean
  - 強制PoPログインまたはその直後の初回試行か。ログイン試行の開始時に固定
- result: !string 100
  - success / rejected / session_unreadable / save_failed / cancelled / unverified

## completed_onboarding
初回インストール後の本体表示を永続化したときに一度。更新と再認証を除外し、開始不明なら開始欄は空で所要秒数を省略。

- start_at: !string 100
  - オンボーディング開始日時
- end_at: !string 100
  - オンボーディング終了日時
- needed_time: !bigint?
  - オンボーディング所要秒数
