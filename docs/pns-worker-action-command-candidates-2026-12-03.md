# Worker action command candidates from APK 7.0.301

Source: extracted Lua TextAssets and `lua-command-protocol-map.json`. This is a static candidate map. It does not prove that a command was sent in a live session, that the server accepts it, or that its name fully describes its effects.

## Task board — module 1 TASK

| Command ID | Command | Candidate role |
|---:|---|---|
| 1 | GET_PLAYER_TASK_LIST | Read-only observation |
| 2 | RECEIVE_TASK | State-change candidate |
| 3 | GET_TASK_REWARD | Reward/claim candidate |
| 5 | BYPASS_TASK | Skip/state-change candidate |
| 6 | GET_TASK_TARGET_REWARD | Target reward/claim candidate |
| 7 | GET_TASK_STATUS | Read-only observation |
| 1001 | PUSH_TASK_CHANGES | Server push / client handler |

## Buildings — module 4 BUILDING

| Command ID | Command | Candidate role |
|---:|---|---|
| 1 | GET_BUILDING_INFO | Read-only observation |
| 2 | CREATE_BUILDING | State-change candidate |
| 3 | DONE_FAST_CREATE | Instant-finish candidate |
| 4 | UPGRADE_BUILDING | State-change candidate |
| 5 | DONE_FAST_UPGRADE | Instant-finish candidate |
| 6 | CANCEL_UPGRADE | State-change candidate |
| 7 | REMOVED_BUILDING | State-change candidate |
| 8 | DONE_FAST_REMOVED | Instant-finish candidate |
| 9 | CANCEL_REMOVE | State-change candidate |
| 10 | QUEUE_DONE_FAST | Queue-finish candidate |
| 11 | QUEUE_FINISH | Queue-finish candidate |
| 13 | USE_SPEED_UP_ITEM | Consumable-use candidate |
| 14 | USE_SPEED_UP_ITEM_BAT | Consumable-use candidate |
| 15 | GET_EMBASSY_INFO | Read-only observation |
| 16 | PLAYER_BEHAVIOR | Unresolved state candidate |
| 17 | BUY_BUILDING_COOL | Purchase/currency candidate |
| 18 | USE_ADD_COOL_TIME | Consumable-use candidate |
| 19 | OPEN_CITY_AREA | Area unlock candidate |
| 20 | BUY_BUILDING_COOL_DAYS | Purchase/currency candidate |
| 21 | QUERY_BUILDING_AREA | Read-only candidate; semantics require confirmation |
| 24 | OPEN_GRID_REWARD | Unlock/reward candidate |
| 25 | REWARD_AREA_REWARD | Reward/claim candidate |
| 39 | OPEN_GRID_REWARD1 | Unlock/reward candidate |
| 1001–1004 | PUSH_BUILDING_* | Server push / client handlers |

## Technology — module 8 COLLEGETECH

| Command ID | Command | Candidate role |
|---:|---|---|
| 1 | GET_TECH_INFO | Read-only observation |
| 2 | STUDY_TECH | State-change candidate |
| 3 | SPEED_UP | Speed-up candidate |
| 4 | CANCEL_STUDY | State-change candidate |
| 5 | QUEUE_DONE_FAST | Queue-finish candidate |
| 6 | STUDY_TECH_IMMEDIATE | Immediate-start candidate |
| 7 | QUEUE_FINISH | Queue-finish candidate |
| 8 | STUDY_TECH_ALL_FULL | Bulk state-change candidate |
| 1001 | PUSH_STUDY_FINISH | Server push / client handler |

## Troops and hospital — module 9 FIGHTER

| Command ID | Command | Candidate role |
|---:|---|---|
| 1 | QUERY_FIGHTER | Read-only observation |
| 2 | RECRUIT | Troop-production candidate |
| 3 | RECRUIT_IMMEDIATE | Immediate-production candidate |
| 4–5 | ITEM_SPEED_UP_FIHGTER / MONEY_SPEED_UP_FIHGTER | Speed-up/currency candidates |
| 6 | CANCEL_RECRUIT | State-change candidate |
| 7 | DISMISS_FIGHTER | Troop-removal candidate |
| 8 | GET_ALL_FIGHTER_INFO | Read-only observation |
| 9–10 | UP_LEVEL / UP_LEVEL_IMMEDIATE | Troop-upgrade candidates |
| 11 | CANCEL_UP_LEVEL | State-change candidate |
| 12 | RECRUIT_FINISH | Queue-finish candidate |
| 31–32 | CURE_FIGHTER / CURE_IMMEDIATE | Healing candidates |
| 33 | CANCEL_CURE | State-change candidate |
| 34–35 | ITEM_SPEED_UP_HOSPITAL / MONEY_SPEED_UP_HOSPITAL | Speed-up/currency candidates |
| 36 | DISMISS_HURT_FIGHTER | Troop-removal candidate |
| 1002–1004 | PUSH_FIGHTER_* / PUSH_PRODUCE_FINISH / PUSH_FINISH_CURE | Server push / client handlers |

## Alliance help — module 17 UNIONHELP

| Command ID | Command | Candidate role |
|---:|---|---|
| 1 | GET_HELP_LIST | Read-only observation |
| 2 | HELP | Alliance-help action candidate |
| 3 | HELP_ALL | Bulk alliance-help action candidate |
| 4 | SEND_HELP | Help-request action candidate |
| 1001–1003 | PUSH_NEW_HELP / PUSH_UPDATE_HELP / PUSH_DELETE_HELP | Server push / client handlers |

## World map — module 19 WORLDMAP

| Command ID | Command | Candidate role |
|---:|---|---|
| 4–6 | ENTER_ASSIGN_MAP / MOVE_ASSIGN / LEFT_ASSIGN_MAP | Map navigation candidates |
| 7–8 | GET_PLAYER_ARMY_DTOS / GET_ARMY_DTOS_TEST | Read-only observation candidates |
| 20 | GET_MARK_INFO | Read-only observation |
| 21–22 | SET_MARK / DELETE_MARK | Map-state candidates |
| 24 | SEARCH_RESOURCE | Read-only search |
| 25 | USE_MARK_ITEM | Consumable-use candidate |
| 26 | GET_MAP_UNION_MEMBERS | Read-only observation |
| 28 | GET_CASTLE_COORDSINFO | Read-only observation |
| 29 | SEARCH_RESOURCE_PLUGINS | Read-only search |
| 1001–1003 | PUSH_WORLD_MAP_* / PUSH_CASTLE_COORDSINFO | Server push / client handlers |

## Resource gathering — module 29 WORLD_COLLECT

| Command ID | Command | Candidate role |
|---:|---|---|
| 1 | GOING_FOR_COLLECT | March / gathering dispatch candidate |
| 2 | GOING_FOR_COLLECT_BACK | March recall candidate |
| 3 | GOING_FOR_COLLECT_TURN | March-turn candidate |
| 4 | GOING_FOR_COLLECT_SPEED | Speed-up candidate |
| 5 | GET_RES_POINT_INFO | Read-only observation |
| 6 | GOING_FOR_SPY | Spy-march candidate |
| 7 | COLLECT_SPY_SPEED | Speed-up candidate |
| 8 | COLLECT_SPY_RECALL | March recall candidate |
| 9 | GET_RESPOINT_ARMY_TIME | Read-only observation |
| 1001–1010 | PUSH_WORLD_MAP_* / PUSH_PLAYER_ARMY_* / PUSH_RESOURCE_BATTLE_END | Server push / client handlers |

## Alliance resource nodes — module 111 UNIONRESOURCE

| Command ID | Command | Candidate role |
|---:|---|---|
| 1 | LIST | Read-only observation |
| 2 | PLACE | Node placement candidate |
| 3 | REMOVE | Node removal candidate |
| 4 | BUILD_OR_COLLECT | Build/gather dispatch candidate |
| 5 | SPEED_UP | Speed-up candidate |
| 6–8 | CALL_BACK / COME_BACK / BUILD_REPATRIATE | March-return candidates |
| 9–10 | GET_RES_POINT_DETAIL / GET_RES_POINT_SIMPLE_INFO | Read-only observation |
| 11 | REPLACE | Node replacement candidate |
| 1001–1008 | PUSH_MAP_* / PUSH_PLAYER_ARMY_* / PUSH_UNION_RESOURCE_* | Server push / client handlers |

## Map scene — module 801 MAP

| Command ID | Command | Candidate role |
|---:|---|---|
| 1–3 | ENTER_MAP / MOVE / LEFT_MAP | Map navigation candidates |
| 10 | SEARCH_RESOURCE | Read-only search |
| 11 | SEARCH_RESOURCE_PLUGINS | Read-only search |

## Interpretation rules

- The "candidate role" column is a conservative classification from command names and Lua send/handler evidence, not a live protocol guarantee.
- `PUSH_*` entries are registered client handlers for server-originated updates; they are not evidence of an outbound Worker action.
- A `GET_*` command is not automatically read-only: reward-related commands are explicitly marked as claim candidates.
- Worker may continue to use the game UI only. This table is for explaining observed client behavior and reviewing adapters, not for direct socket/API dispatch.
- No request replay, packet injection, endpoint probing, or authentication bypass is allowed.
- All mutating candidates remain disabled until a reviewed UI adapter, live preflight, cost/balance/capacity checks, durable idempotency receipt, and postcondition verification exist.
