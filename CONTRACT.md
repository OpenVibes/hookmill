# Hookmill HTTP contract v1

Frozen client contract. Paths below are relative to /api/v1 unless called absolute. JSON uses UTF-8. IDs are positive integers. Dates are YYYY-MM-DD, timestamps are UTC ISO 8601 strings. Query parameters are optional unless marked required. Lists use JSON arrays. In the compact schema below, s = string, i = integer, n = number, b = boolean, obj = JSON object, T[] = array of T, T|null = nullable. A trailing ? on a field name means it can be omitted on input. Empty requests have no required fields.

All successful operations return 200 except generation (202), and redirects (307). Error JSON is {detail:s}. Bad domain values 400, missing/expired credentials 401, insufficient scope or CSRF 403, unknown resource 404, conflicting state or stale lease 409, missing upload length 411, excessive size 413, invalid request schema 422, login throttle 429, unavailable upstream 503. Downloads support HTTP range responses. Clients ignore extra fields.

Public routes are marked P. All other GETs require a session or full/read key. Mutations require full access. Use Authorization: Bearer hms_… or hmk_… or the HttpOnly SameSite=Strict hms cookie. Cookie mutations require X-Hookmill: 1 (login/register are public). Source configuration is owner-only. The workspace is shared among registered accounts.

## Representations

    User {id:i,email:s,name:s,role:owner|member,created_at:timestamp}
    Key {id:i,name:s,scope:full|read,prefix:s,created_at:timestamp,last_used_at:timestamp|null}
    Session {id:i,name:s,current:b,last_used_at:timestamp|null}
    Source {id:i,kind:manual|daytrail,name:s,url:s,key_last4:s,enabled:b,last_sync:timestamp|null,last_error:s}
    Material {id:i,source_id:i,day:date,kind:day|project|artifact|commit|session|note|upload|agent,title:s,text:s,meta:obj,ref:s,thumb:s|null,project:s,asset_ids:i[],used_count:i}
    Voice {profile:s,language:s,max_emoji:i,hashtags:b}
    Suggestion {id:i,day:date,angle:Angle,text:s,parts:s[],why:s,material_ids:i[],media_hint:s,score:n,status:new|kept|dismissed,model:s,created_at:timestamp}
    Angle = launch|progress|stat|build-in-public|one-liner|thread|behind-the-scenes
    Draft {id:i,text:s,parts:s[],status:draft|ready|posted|skipped,asset_ids:i[],material_ids:i[],suggestion_id:i|null,order_id:i|null,planned_for:date|null,posted_at:timestamp|null,posted_url:s,notes:s,revisions:Revision[],chars:i[],over:b[],created_at:timestamp,app_id:i|null,app:App|null,media:Media[],deleted_at:timestamp|null}
    App {id:i,name:s,icon_asset_id:i|null,icon:s|null}
    Media {id:i,kind:s,name:s,thumb:s|null,preview:s|null,duration:n|null,width:i|null,height:i|null}
    Revision {text:s,parts:s[],at:timestamp}
    Order {id:i,kind:Kind,title:s,brief:s,material_ids:i[],spec:Spec,agent:Agent,status:queued|taken|working|done|failed|cancelled,runner:s,lease_until:timestamp|null,notes:Note[],outputs:i[],draft_id:i|null,created_at:timestamp,finished_at:timestamp|null,summary:s,error:s,attempts:i}
    Kind = post|thread|poster|banner|card|video|clip|carousel|any
    Agent = codex|claude|any
    Spec {size?:x-post|x-header|square|vertical|custom,width?:i,height?:i,seconds?:n,style?:s}
    Note {at:timestamp,text:s}
    Asset {id:i,kind:image|video|audio|text|file,name:s,mime:s,size:i,width:i|null,height:i|null,duration:n|null,sha256:s,thumb:s|null,url:s,source:order|upload|material,order_id:i|null,created_at:timestamp}
    Activity {id:i,at:timestamp,who:s,via:s,action:s,target:s,can_undo:b,undone:b}
    Change {id:i,at:timestamp with offset,kind:s,object:s,title:s,actor:{type:me|agent|app,name:s,via:web|api|mcp|system},summary:s,can_undo:b,undone:b}
    Job {id:i,status:queued|working|done|failed,suggestion_ids:i[],error:s}
    Runner {name:s,agents:s[],last_seen:timestamp}
    Settings {ai:b,model:s,clean_days:i,trash_days:i}
    OK {ok:b}

Since 0.1.1 lists and GET /{type}/{id} of material, suggestions, drafts, orders and assets also carry created_at and updated_at (timestamp|null). A `when` is a date, a date-time or words such as yesterday and last 7 days, and `by` is created (default) or updated: docs/CHANGES.md. Without from, to and by every answer is the one it was. The from and to of material go by its day, unless by is given.

Asset and thumbnail URLs are server-relative. Storage paths and encrypted source keys are internal. For a single post parts=[] and text holds the content. For a thread parts is the entire ordered thread including its first post, and text mirrors parts[0]. chars and over are arrays parallel to the effective parts ([text] for a single). The limit is 280 per part. Drafts may be over the limit while editing. Attach at most four images or one video across the draft. Revision indexes start at zero, oldest first. Count material use by linked drafts.

## Account and workspace

    GET /health P -> {app:"hookmill",version:s,ok:b}
    GET /auth/state P -> {needs_owner:b,registration_open:b}
    POST /auth/register P {email:s,password:s,name?:s} -> {user:User,token:s}
    POST /auth/login P {email:s,password:s,device?:s} -> {user:User,token:s}
    GET /auth/me -> {user:User}
    PATCH /auth/me {name?:s} -> {user:User}
    POST /auth/logout {} -> OK
    POST /auth/logout-all {} -> OK (revokes all sessions and keys)
    POST /auth/password {current:s,new:s} -> OK
    GET /auth/sessions -> {sessions:Session[]}
    GET /keys -> {keys:Key[]}
    POST /keys {name?:s,scope?:full|read} -> {key:Key,token:s}
    DELETE /keys/{id} -> OK
    GET /today?day=date -> {day:date,material:Material[],suggestions:Suggestion[],drafts:Draft[],orders:Order[]}
    GET /calendar?month=YYYY-MM -> {days:[{day:date,material_count:i,drafts:Draft[]}],streak:i}
    GET /voice -> Voice
    PATCH /voice {profile?:s,language?:s,max_emoji?:i,hashtags?:b} -> Voice
    GET /settings -> Settings
    PATCH /settings {ai?:b,model?:s,clean_days?:i,trash_days?:i} -> Settings
    GET /runners -> {runners:Runner[]}
    GET /activity?from=when&to=when -> {activity:Activity[]}
    GET /changes?from=when&to=when&kinds=s&actor=s&limit=i&cursor=s -> {changes:Change[],next_cursor:s|null}
    POST /activity/{id}/undo {} -> OK

Today defaults to the server's current UTC day. Drafts match planned, posted or created day. Orders match creation day. Calendar includes planned and posted dates. Streak counts consecutive posting days ending today or yesterday. Runners appear for ten minutes after last contact.

## Sources, material and ideas

    GET /sources -> {sources:Source[]}
    POST /sources {name:s,url:s,key:s,enabled?:b,kind?:"daytrail"} -> Source
    PATCH /sources/{id} {name?:s,url?:s,key?:s,enabled?:b} -> Source
    POST /sources/{id}/test {} -> {ok:b,days:i}
    POST /sources/{id}/sync {} -> {source:Source,count:i}
    GET /material?source_id=i&kind=s&day=date&from=when&to=when&by=s&project=s&q=s -> {material:Material[]}
    POST /material {title:s,text:s,day?:date,project?:s} -> Material
    POST /material/upload multipart(file,day?:date,title?:s,project?:s) -> Material
    GET /material/{id}/thumb -> image bytes
    GET /suggestions?day=date&status=s&from=when&to=when&by=s -> {suggestions:Suggestion[]}
    POST /suggestions/generate {day?:date,from?:date,to?:date,count?:i,angle?:Angle} -> Job (202)
    GET /suggestions/jobs/{id} -> Job
    POST /suggestions/{id}/keep {} -> Draft
    POST /suggestions/{id}/dismiss {} -> Suggestion

Choose day or an inclusive from/to pair, default today, count 1–20 (default 6). Poll the job or refresh on suggestions.generated. Empty material produces zero ideas. Sync count is rows processed including updates. Manual source exists automatically. The test uses the stored connection and reads today's digest without importing it.

## Drafts, media and orders

    GET /drafts?status=s&from=when&to=when&by=s&trash=b&app_id=i -> {drafts:Draft[]}
    GET /drafts/{id} -> Draft
    POST /drafts DraftInput -> Draft
    PATCH /drafts/{id} Partial<DraftInput> -> Draft
    POST /drafts/{id}/restore {index:i} -> Draft
    DraftInput {text?:s,parts?:s[],asset_ids?:i[],material_ids?:i[],status?:s,planned_for?:date|null,posted_url?:s,notes?:s,app_id?:i|null,app?:s}
    POST /drafts/trash {ids:i[]} -> {drafts:Draft[]}
    POST /drafts/untrash {ids:i[]} -> {drafts:Draft[]}
    POST /drafts/purge {ids:i[]} -> {count:i} (only from the trash, for good)
    GET /apps -> {apps:(App + drafts:i)[]}
    POST /apps {name:s} -> App
    PATCH /apps/{id} {name:s} -> App
    DELETE /apps/{id} -> OK (its posts stay)
    POST /apps/{id}/icon multipart(file) -> App
    GET /apps/{id}/icon -> image bytes
    GET /assets?kind=s&order_id=i&from=when&to=when&by=s -> {assets:Asset[]}
    GET /assets/{id} -> Asset
    POST /assets multipart(file) -> Asset
    GET /assets/{id}/download -> bytes (session, key or query sig=s)
    GET /assets/{id}/thumb -> image bytes (session, key or query sig=s)
    GET /assets/{id}/preview -> a few silent seconds of a video (session or key)
    POST /assets/{id}/still {at:n} -> Asset (picks the still of a video, in seconds)
    GET /assets/{id}/signed -> {url:s,expires_at:timestamp}
    GET /orders?status=s&from=when&to=when&by=s -> {orders:Order[]}
    GET /orders/{id} -> Order
    POST /orders {kind:Kind,title:s,brief:s,material_ids?:i[],spec?:Spec,agent?:Agent,draft_id?:i} -> Order
    POST /orders/{id}/cancel {} -> Order
    POST /orders/{id}/rerun {} -> Order (new queue entry)

Since 0.2.0 a post can belong to an app, and a list of posts carries what a client needs to show it: app, and media with a still and, for a video, a preview. DraftInput takes app_id, or app with a name (a new name makes a new app). A post counts as completed when its status is posted or skipped. Posts in the trash have deleted_at and are missing from every list except trash=true. With clean_days above 0 the server moves posted posts to the trash that many days after posted_at; skipped posts, and posts somebody took back out of the trash, stay. The trash is emptied after trash_days (0 = never). Undo works for trash and restore, not for purge.

A media-only order can target an existing draft. On success compatible outputs attach in upload order up to the media limit. For a standalone order, post text or usable media creates a draft. Other files remain order outputs. Posted status is explicitly set by the client after owner action. The web opens an X intent for one part at a time.

## Runner protocol

    POST /runner/next {agents:s[],name?:s} -> {order:Order|null,lease:s|null,agent:s|null,voice:Voice|null,material:Material[]}
    POST /runner/orders/{id}/renew {} -> {cancel:b,lease_until:timestamp|null}
    POST /runner/orders/{id}/notes {text:s} -> Order
    POST /runner/orders/{id}/assets multipart(file) -> Asset
    POST /runner/orders/{id}/finish {ok:b,summary:s,draft_text?:s,error?:s} -> Order

Runner needs a full API key. All operations after claim also send X-Hookmill-Lease with the opaque claim token. Claim atomically takes the oldest compatible order. Renew immediately to enter working, then every 30 s during work and uploads. The lease lasts 120 s. Cancellation returns cancel=true to its lease holder. A lost/expired lease yields 409 and the worker stops. After the first lapse, retry with a fresh lease and cleared attempt outputs. A second lapse fails. Repeated uploads of identical bytes under the same filename within an attempt return the same asset. Split draft_text on a line containing only --- . Last 300 notes retained. Worker uploads all deliverables, including post.txt and NOTES.md, before finishing.

## Events, MCP and static routes

    GET /stream -> text/event-stream
    PUT /uploads/{token} raw bytes -> Asset (single-use expiring capability, Content-Length required)
    GET /runner.py P (absolute) -> Python source
    GET / P (absolute) -> landing HTML
    GET /app P (absolute) -> redirect /app/
    GET /app/ P (absolute) -> web application and static files
    GET /api/docs and /api/openapi.json P (absolute) -> interactive documentation and schema
    GET,POST,DELETE /mcp (absolute, optional trailing slash) -> MCP streamable HTTP, Bearer hmk_ only

SSE sends default message frames containing JSON {type:s,id:i}. Types: order.queued, order.taken, order.working, order.note, order.output, order.done, order.failed, order.cancelled, suggestions.generated, draft.changed, material.changed, asset.created, voice.changed, source.changed, activity.undo. ID identifies the changed resource (job ID for generation). Clients refetch on reconnect; no replay cursor.

MCP tools return the REST result objects. Read keys expose overview() -> {orders:Order[],drafts:Draft[],suggestions:Suggestion[],sources:Source[]}, get_voice(), get_material(day?,from?,to?,by?,kind?,q?), list_suggestions(day?,status?), list_drafts(status?,trash?), list_apps(), list_assets(kind?,order_id?), and since 0.1.1 list_orders(status?), get_order(id) and changes(from?,to?,kinds?,actor?,limit?,cursor?) -> {changes:Change[],next_cursor}. All four lists also take from?, to? and by?. Full keys additionally expose add_material(title,text,day?,project?) (kind agent), suggest_posts(day?,from?,to?,count?,angle?) -> Job, create_draft(text,parts?,material_ids?,asset_ids?,app?,notes?,planned_for?), update_draft(id, optional DraftInput fields), trash_drafts(ids), restore_drafts(ids), save_app(name,icon_asset_id?), queue_order(kind,title,brief,material_ids?,size?,seconds?,agent?), next_order(agents?), order_note(id,text), finish_order(id,summary,draft_text?), start_upload(name,order_id?) -> {token:s,url:s,curl:s}, finish_upload(token) -> Asset. Parameters have the corresponding REST field types. Upload capability lasts 10 min and belongs to the initiating key. Order-scoped MCP tools use the claim held by that key. Notes extend that claim. Use a separate key for each independent MCP worker.
