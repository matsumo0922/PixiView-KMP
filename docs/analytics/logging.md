# Firebase Analytics のログの語彙と集計方法

## 送信単位

[カテゴリ別のイベント定義](../../scripts/daifuku/log_definitions/)の直下にある Markdown がイベント一覧を兼ねる。ファイル名から拡張子を除いたカテゴリと、`##` の見出しを `_` で連結してイベント名にする。例えば `posts.md` の `download` は `posts_download` になる。発火条件、集計単位、値の区分は各イベントの説明を参照する。`obsoleted/` は生成対象外。

Android と iOS は同じ定義から生成したイベントを `LogConfigurator` 経由で送る。`event_category` と `event_name` はイベント名の組み立てにだけ使う。共通のイベントパラメータは 0 個。例えば `pop_attempted` の固有パラメータは 11 個で、残りは 14 個となる。

画面と背景の新着確認は、保存済みの設定を使って、アプリの初回イベント送信前に次のユーザー情報を設定する。初期化前のイベントはメモリに保持し、初期化後に送る。SDK の自動収集イベントはこの制御の対象外。画面側は設定の変更も購読する。

- User-ID は `Setting.pixiViewId` に保存するランダムな UUID。空の場合に限り、設定の更新処理内で発行する。FANBOX のアカウントを識別する値ではなく、複数端末を同一人物として集計できない。メールアドレスなど個人を特定できる情報を使わない。[Firebase の User-ID](https://firebase.google.com/docs/analytics/userid)
- ユーザー属性は下表の `user` の行に定義する。`settings_update` は保存が確定した設定変更ごとに発火し、変更内容は `property_name` と `old_value`、`new_value` で判定する。`source=migration` の場合は Cookie 移行の成功と失敗を記録し、旧データの削除失敗は移行成功とは別に記録する。

認証と表示形式、通知権限は未確定なら unknown とする。認証の単発の照会失敗では更新せず、ログアウトとアカウント変更で表示形式をリセットする。背景処理は前面の設定を上書きしない。

## 語彙の原本

standard は screen_view 専用の標準パラメータ。追加登録は不要。

この表を `LogDefinitionTest` が読み取る。1 行につき 1 項目とし、列の順序を維持する。`dimension` はイベント単位のカスタムディメンション、`metric` はカスタム指標、`user` はユーザー単位のカスタムディメンションとして登録する区分。`BQ` は BigQuery だけで分析し、GA4 にはカスタム定義を登録しない。いずれも Firebase に送信するため、`BQ` でも機密情報を記録しない。

- `!integer` と `!bigint` は Kotlin の Int と Long。SDK には Long、BigQuery には `int_value` として渡る。`?` は省略可能で、null の項目は送らない。`!boolean` は文字列 `true` または `false` に変換する。
- `!string 100` は数字だけでも文字列として SDK に渡す。上限超過時は先頭 100 Unicode コードポイントで切り、サロゲートペアを分割しない。URL とログインの最終ホストは許可リストと固定パターンで分類し、未知の場合は `other` とする。パスの可変部分やクエリ、フラグメントは送信しない。保存先パスの設定値は `set` または `unset` で表現する。
- `!string 36` はユーザー属性の固定列挙値。イベント定義では語彙の型名の直後に `?` を付けて省略可能にできる（`!string 100` に対する `!string? 100`、`!bigint` に対する `!bigint?` など）。基底型と長さは維持し、語彙で省略可能な項目は定義でも省略可能にする。
- コメント本文、設定の一括ダンプ、認証情報、利用者が入力した任意の文章は含めない。ID や URL のように種類が多い値は `BQ` に限定する。`type` や `result` の意味はイベントごとに異なるため、集計時はイベント名を指定する。

| 範囲 | 名前 | 定義型 | 意味 | 値の例 | GA4 |
|---|---|---|---|---|---|
| user | is_developer | !boolean | 開発者モード（isDeveloperMode） | true | user |
| user | is_plus | !boolean | Plus契約モード（isPlusMode） | true | user |
| user | is_tester | !boolean | テスト利用者（isTestUser） | true | user |
| user | library_mode | !string 36 | unknown / simplified / normal | unknown | user |
| user | login_state | !string 36 | unknown / logged_in / logged_out | unknown | user |
| user | notification_permission | !string 36 | unknown / enabled / disabled | unknown | user |
| event | comment_id | !string 100 | 対象コメントのID | 123 | BQ |
| event | count | !integer | 端末での強制再ログインの累計回数 | 2 | metric |
| event | days_since_first_launch | !integer | 初回起動からの経過日数（未記録は-1） | 12 | dimension |
| event | elapsed_ms | !bigint | PoP試行の所要ミリ秒 | 378 | metric |
| event | elapsed_s | !integer | WebViewでのPoP完了までの秒数。保存受付から全 request 終端までの秒数 | 5 | metric |
| event | end_at | !string 100 | オンボーディング終了日時 | 2026-01-01T12:01:00Z | BQ |
| event | endpoint | !string 100 | PoP要求を受けたAPI名 | post.info | dimension |
| event | error_code | !string 100 | PoPの拒否理由または鍵操作のエラーコード | force_refresh | dimension |
| event | error_kind | !string 100 | ログイン確認不能の理由（FanboxErrorKind）。全画面エラーは FanboxErrorKind または session_unreadable / unknown | Network | dimension |
| event | error_type | !string 100 | 購入失敗の種別 | StoreProblemError | dimension |
| event | extension | !string 100 | 保存対象の拡張子 | jpg | dimension |
| event | failure | !string 100 | PoP手続きの失敗理由 | challenge_missing | dimension |
| event | failure_count | !integer | 最終失敗 item 数 | 2 | metric |
| event | has_app_key | !boolean | アプリの鍵ストアにPoP鍵が存在するか | true | dimension |
| event | has_trial | !boolean | 対象プランに無料体験があるか | true | dimension |
| event | initial_plan | !string 100 | 課金画面の初期選択プラン | monthly | dimension |
| event | intro_offer_cycle | !integer | 導入価格の提示周期番号 | 1 | dimension |
| event | is_annual_offer_shown | !boolean | 年額への変更導線を表示したか | true | dimension |
| event | is_csrf_refreshed | !boolean | 手続き前に空のCSRFトークンを再取得したか | true | dimension |
| event | is_eligible | !boolean | 起動回数が3回以上か | true | dimension |
| event | is_forced | !boolean | 強制PoPログインまたはその直後の初回試行か。ログイン試行の開始時に固定 | false | dimension |
| event | is_intro_offer_period | !boolean | 導入価格の提示期間内か | true | dimension |
| event | is_logged_in | !boolean | ログインが成立したか | true | dimension |
| event | is_plan_loaded | !boolean | プラン取得に成功したか | false | dimension |
| event | is_retry | !boolean | 同種操作の再試行か | true | dimension |
| event | is_success | !boolean | 操作がイベント固有の成功条件を満たすか | true | dimension |
| event | is_trial_offered | !boolean | 取得したプランに無料体験の選択肢があるか | false | dimension |
| event | key_state | !string 100 | PoP鍵の状態 | loaded | dimension |
| event | last_host | !string 100 | ログイン画面の最終ホスト。www.fanbox.cc / fanbox.cc / creator.fanbox.cc / accounts.pixiv.net / www.pixiv.net / other | www.fanbox.cc | dimension |
| event | last_path | !string 100 | PoP完了直前の既知パス | /pop | dimension |
| event | last_purchase_result | !string 100 | 課金画面を閉じる直前の購入結果 | cancelled | dimension |
| event | login_result | !string 100 | ログイン確認結果 | logged_in | dimension |
| event | message_count | !integer | 新着メッセージ数 | 3 | dimension |
| event | method | !string 100 | ログイン方法。web / session_id | web | dimension |
| event | minutes_since_last_pop_success | !integer | 前回PoP成功からの経過分（未記録は-1） | 30 | metric |
| event | mode | !string 100 | WebViewのPoPモード | verify | dimension |
| event | needed_time | !bigint? | オンボーディング所要秒数 | 60 | metric |
| event | new_value | !string 100 | 変更後の設定値 | true | BQ |
| event | offer_cycle | !integer | バナー提示の周期番号 | 2 | dimension |
| event | offer_type | !string 100 | バナーの特典種別 | free_trial | dimension |
| event | offering_id | !string 100 | RevenueCatのOffering識別子 | default | dimension |
| event | old_value | !string 100 | 変更前の設定値 | false | BQ |
| event | operation_id | !string 100 | 保存操作ごとのランダム値。終了後は再利用しない | UUID | BQ |
| event | parent_comment_id | !string 100 | 返信先コメントのID | 234 | BQ |
| event | plan | !string 100 | 選択または購入対象のプラン | annual | dimension |
| event | plan_type | !string 100 | 判定した契約種別 | MONTHLY | dimension |
| event | pop_db | !string 100 | WebViewにPoP用DBが存在するか | unknown | dimension |
| event | pop_detected | !boolean | ログイン画面でPoP遷移を検知したか | true | dimension |
| event | post_count | !integer | 新着投稿数 | 2 | dimension |
| event | post_id | !string 100 | 対象投稿のID | 123 | BQ |
| event | property_name | !string 100 | 変更対象の設定名 | isPlusMode | dimension |
| event | reason | !string 100 | 画面を閉じた操作またはPoP遷移理由。解約抑止は sheet_dismiss / close_button / back、Web 遷移は rejected | rejected | dimension |
| event | referrer | !string 100 | 遷移元または表示契機の画面。投稿表示は直前の固定画面名、通知指定先は notification、履歴なしは unknown。操作では開始画面の固定名。権限は dialog / notify_tab / settings。復元は課金画面の流入元、リワード案内は表示画面 | Home | dimension |
| event | request_count | !integer | 操作で受理した request 数 | 2 | metric |
| event | required | !string 100 | 403応答が要求するPoP種別 | register | dimension |
| event | result | !string 100 | イベントごとの処理結果。ログイン終端は success / rejected / session_unreadable / save_failed / cancelled / unverified、投稿表示は viewable / restricted。検索は found / empty / error、発見は ready / partial / empty / error、保存は success / partial / failed / cancelled / interrupted / empty。リワードは earned / not_earned / show_failed、UMP は completed / timeout / update_error / form_error、復元は restored / inactive / failed、レビュー API は success / failed | shown | dimension |
| event | retry_status | !integer | 再送時のHTTPステータス（応答なしは0） | 200 | dimension |
| event | root_comment_id | !string 100 | スレッドの先頭コメントID | 123 | BQ |
| event | screen_class | !string 100 | 画面の固定クラス名 | PostDetail | standard |
| event | screen_name | !string 100 | 画面の固定名 | post_detail | standard |
| event | screen_route | !string 100 | 遷移先の画面。エラー表示先の固定名または startup | Home | dimension |
| event | source | !string 100 | PoP遷移を検知した箇所。保存元は creator_bulk / post_detail / image_viewer。設定は manual / default / sync / migration | interceptor | dimension |
| event | start_at | !string 100 | オンボーディング開始日時 | 2026-01-01T12:00:00Z | BQ |
| event | stay_time | !bigint | アプリ表示から停止までの秒数 | 45 | metric |
| event | steps | !string 100 | PoPの処理順とHTTPステータス | challenge:200,register:200 | dimension |
| event | success_count | !integer | 最終保存成功 item 数 | 2 | metric |
| event | trigger | !string 100 | ログイン確認の契機。前面化は normal / notification / deep_link。UMP は startup / settings、guest は foreground / background（状態不明時は省略） | redirect | dimension |
| event | type | !string 100 | 保存対象種別またはPoP成功からの経過区分。投稿形式は article / image / file / text / html / video / unknown。反応は add / remove / follow / unfollow、検索は creator / tag / creator_posts、発見は simplified / normal、保存は image / file / whole_post、リンクは plan / support / other。広告選択は watch / plus / close、権限要求は dialog / settings | image | dimension |
| event | unsubscribe_detected_at_millis | !bigint? | 解約検知のUnix時刻（ミリ秒） | 1767225600000 | BQ |
| event | url | !string 100 | 許可ホストと固定パターンのみ。未知は other | https://www.fanbox.cc/@creator/plans | BQ |
| event | version | !string 100 | bundleのビルド元のコミットまたはローカル識別子 | local | dimension |

## 上限と登録

[収集上限](https://support.google.com/analytics/answer/9267744?hl=en)、[Android SDK](https://firebase.google.com/docs/reference/android/com/google/firebase/analytics/FirebaseAnalytics)、[iOS SDK](https://firebase.google.com/docs/reference/swift/firebaseanalytics/api/reference/Classes/Analytics)に従う。

- イベント名とパラメータ名は各 40 文字以内。イベントごとに 25 パラメータ以内。標準プロパティで通常の文字列値は 100 文字以内。
- User-ID は 256 文字以内。ユーザー属性は 25 個まで、名前は 24 文字以内、値は 36 文字以内。
- 名前は英小文字で始め、英小文字、数字、アンダースコアで構成する。予約名と接頭辞 `firebase_`、`google_`、`ga_` を避ける。

[標準プロパティの設定上限](https://support.google.com/analytics/answer/12229528?hl=en)はイベント単位のディメンション 50、ユーザー単位 25、カスタム指標 50。表の区分は登録対象を表す。実際の登録状況は GA4 管理画面のカスタム定義で確認する。

## 追加と変更

1. 調べたい指標、分母、発火条件と 1 回の単位を確認する。自動収集項目と既存イベントで取得できる情報は再送しない。意味・単位・型が一致する語彙を再利用する。
2. 表現できない場合だけ、この表に範囲、名前、型、意味、例、区分を追加する。GA4 で切り分ける少数の分類は dimension、合計や平均に使う量は metric、利用者の継続的な状態は user とする。登録枠、個人情報、値の種類数をレビューする。
3. カテゴリの Markdown に見出し、説明、`- 名前: 型` とその説明を書く。廃止定義は `obsoleted/` に保存する。ユーザー属性は `Setting.analyticsUserProperties()` と照合し、文字列の値域は `Attribute` に定義する。
4. リポジトリ直下で次を実行する。生成先の `core/logs/src/commonMain` と定義、テンプレートを同じ PR に含める。呼び出し側では例えば `ApplicationLog.open("normal").send()` のように生成された関数を使う。

```sh
bundle install
bundle exec ruby scripts/daifuku/generate-log-classes.rb
./gradlew :core:logs:testAndroidHostTest :core:logs:detekt
```

5. Android の Logcat または Xcode のコンソールで `Analytics:` を検索する。`Napier.d` は SDK に渡す直前にイベント名と、型変換・文字列の切り詰め・null の除外を適用したパラメータを JSON で出力する。初期化待ちのイベントは保留を解除して送信するときに出力する。[DebugView](https://firebase.google.com/docs/analytics/debugview) または専用端末の SDK ログで、送信順、パラメータ、成功・失敗時の回数を確認する。登録が必要なものは GA4 で表の範囲と名前を照合して登録し、Data API のメタデータを確認する。

## 集計

[GA4 Data API](https://developers.google.com/analytics/devguides/reporting/data/v1/api-schema) で `eventName` を絞り、例えば `customEvent:referrer` と `customUser:is_plus` をディメンション、`eventCount` と `customEvent:stay_time` を指標に指定する。`stay_time` の合計は `application_close` を対象とする。`count` は通算値なのでイベント数の代わりに合計しない。未記録を示す -1 は平均から除外する。

[BigQuery Export](https://support.google.com/analytics/answer/7029846?hl=en) では次の標準列を使う。

| 情報 | 標準ディメンション | BigQuery の列 | 制約 |
|---|---|---|---|
| アプリのバージョン | appVersion | app_info.version | application_version_name に対応。application_version_code と同一のビルド番号列はない |
| プラットフォーム | platform | platform | ANDROID、IOS。課金管理画面の判定にも使う |
| OS とバージョン | operatingSystem、operatingSystemVersion | device.operating_system、device.operating_system_version | platform_version と表記が異なる場合がある |
| 機種 | mobileDeviceBranding、mobileDeviceModel | device.mobile_brand_name、device.mobile_model_name、device.mobile_marketing_name | device と粒度が異なる。device_abis の ABI 一覧とは対応しない |
| 時差 | BigQuery で参照 | device.time_zone_offset_seconds | time_zone の地域名は復元できない |

固定値の `user_agent`、ABI、タイムゾーン名は送信しない。2.4.5 以前のデータと混在する期間はバージョン文字列を大小比較せず、新形式の値が欠ける行だけ旧形式を参照する。ユーザー属性とイベントパラメータはそれぞれ相関サブクエリで展開し、行数の掛け合わせを避ける。次は日付を指定して遷移元ごとのイベント数と ID 数を集計する例。ID 自体は出力しない。

```sql
WITH events AS (
  SELECT event_name, platform, app_info.version AS version,
    device.mobile_model_name AS model,
    COALESCE(user_id, (SELECT value.string_value FROM UNNEST(event_params)
      WHERE key = 'pixiview_id')) AS installation,
    COALESCE((SELECT value.string_value FROM UNNEST(user_properties)
      WHERE key = 'is_plus'), (SELECT value.string_value FROM UNNEST(event_params)
      WHERE key = 'is_plus')) AS plus,
    (SELECT COALESCE(value.string_value, CAST(value.int_value AS STRING),
                     CAST(value.double_value AS STRING))
     FROM UNNEST(event_params) WHERE key IN ('referrer', 'referer')
     ORDER BY key = 'referrer' DESC LIMIT 1) AS referrer
  FROM `pixiview-b5dc7.analytics_413880783.events_*`
  WHERE _TABLE_SUFFIX BETWEEN '20261201' AND '20261207'
    AND event_name IN ('navigation_navigate', 'navigation_open_url')
)
SELECT event_name, platform, version, model, plus, referrer,
       COUNT(*) AS events_count, COUNT(DISTINCT installation) AS installations
FROM events
GROUP BY event_name, platform, version, model, plus, referrer;
```

`is_developer` と `is_tester` も同様にユーザー属性を優先する。数値に見える `post_id` などは上の `referrer` と同様に複数の型を参照する。数値として記録された先頭ゼロは復元できない。旧形式の文字列 `"null"` と欠損を同一視する項目は `NULLIF` で正規化する。ID の欠損行はイベント数に含み、ID 数からは除外する。

投稿のいいね、コメントの送信・いいね・削除はアプリの版と `is_success` の有無で分離し、成否のないタップは成功率の分母から除外する。保存操作数は `posts_download_finished`、個別結果は `posts_download` で集計する。
