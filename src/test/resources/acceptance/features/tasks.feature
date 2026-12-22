Feature: Tasks

  Background:
    Given "sanxei" has a valid token with activities "run task, get task"

  Scenario: TOKEN_CLEANUP_TASK task removes expired tokens
    And an expired token exists for "olduser" in the database
    When they run the "tokenCleanupTask" task
    Then the task completes with status "SUCCESSFUL"
    And the expired token for "olduser" has been removed

  Scenario: TASK_CLEANUP_TASK removes old task records
    And an old task record exists in the database
    When they run the "taskCleanupTask" task
    Then the task completes with status "SUCCESSFUL"
    And the old task record has been removed

  Scenario: CACHE_CLEAR_TASK clears the data cache
    And a "WOW" entity "Sanxei" on realm "Silvermoon" region "eu" exists with cached data "wowClassicEntity"
    When they run the "cacheClearTask" task
    Then the task completes with status "SUCCESSFUL"
    And the data cache is empty

  Scenario: CACHE_LOL_DATA_TASK caches LOL entity data
    And a LOL entity "GTP ZeroMVPs" with tag "EUW" exists in the database
    When they run the "cacheLolDataTask" task
    Then the task completes with status "SUCCESSFUL"
    And the LOL data cache contains an entry for "GTP ZeroMVPs" "EUW"

  Scenario: CACHE_WOW_DATA_TASK caches WOW entity data
    And a current WOW season exists in the database
    And a "WOW" entity "Sanxei" on realm "Silvermoon" region "eu" exists in the database
    When they run the "cacheWowDataTask" task
    Then the task completes with status "SUCCESSFUL"
    And the data cache contains a "WOW" entry for "Sanxei" "Silvermoon" "eu"

  Scenario: CACHE_WOW_CLASSIC_DATA_TASK caches WOW HC entity data
    And a "WOW_CLASSIC" entity "Sanxei" on realm "Silvermoon" region "eu" exists in the database
    When they run the "cacheWowClassicDataTask" task
    Then the task completes with status "SUCCESSFUL"
    And the data cache contains a "WOW_CLASSIC" entry for "Sanxei" "Silvermoon" "eu"

  Scenario: CACHE_WOW_FOREVER_DATA_TASK caches WOW Forever entity data
    And a WOW_FOREVER entity "Sanxei" with surname "Tarde" region "eu" exists in the database
    When they run the "cacheWowForeverDataTask" task
    Then the task completes with status "SUCCESSFUL"
    And the data cache contains a "WOW_FOREVER" entry for "Sanxei" "Tarde" "eu"

  Scenario: UPDATE_LOL_ENTITIES_TASK updates LOL entity names
    And a LOL entity "GTP ZeroMVPs" with tag "EUW" exists in the database
    When they run the "updateLolEntitiesTask" task
    Then the task completes with status "SUCCESSFUL"
    And the LOL entity has been renamed to "GTP キャプテン" "KAKO"

  Scenario: UPDATE_WOW_CLASSIC_GUILDS task updates guild members
    And a WOW_CLASSIC guild "SilvermoonBrotherhood" on realm "Silvermoon" region "eu" is associated with view "test-view-id"
    When they run the "updateWowClassicGuilds" task
    Then the task completes with status "SUCCESSFUL"
    And WOW_CLASSIC entities exist for the guild members

  Scenario: UPDATE_WOW_GUILDS task refreshes the associated view's roster
    And a current WOW season exists in the database
    And a WOW guild view exists in the repository with entities associated
    And the current roster is retrieved from the Blizzard API
    When the WOW guild updater is processed
    Then the associated view is updated with the current roster
    And the task completes with status "SUCCESSFUL"

  Scenario: UPDATE_WOW_FOREVER_GUILDS task syncs the view with the current guild roster
    And a WOW_FOREVER guild view tracks "TSALAB" with a renamed member and a member who left the guild
    When they run the "updateWowForeverGuilds" task
    Then the task completes with status "SUCCESSFUL"
    And the WOW_FOREVER guild view has the 27 roster members, the renamed one renamed in place and not the one who left

  Scenario: UPDATE_MYTHIC_PLUS_SEASON task updates mythic plus dungeons from current expansion
    And a current WOW season exists in the database
    When they run the "updateMythicPlusSeason" task
    Then the task completes with status "SUCCESSFUL"
    And a new WOW season "TWW Season 4" has been added

  Scenario: CACHE_GAME_VIEW_DATA_TASK caches entities for a specific view
    And a LOL view "test-lol-view" exists
    When they run the "cacheGameViewDataTask" task with viewId "test-lol-view"
    Then the task completes with status "SUCCESSFUL"
    And the LOL data cache contains an entry for "GTP ZeroMVPs" "EUW"

  Scenario: UPDATE_MYTHIC_PLUS_SEASON task fails when no WOW expansion exists
    When they run the "updateMythicPlusSeason" task
    Then the task completes with status "ERROR"

  Scenario: CACHE_GAME_VIEW_DATA_TASK fails when no viewId is provided
    When they run the "cacheGameViewDataTask" task
    Then the task completes with status "ERROR"

  Scenario: Admins see why a task failed
    Given "sanxei" has a valid token with activities "run task, get task, get task errors"
    When they run the "cacheGameViewDataTask" task
    Then the task completes with status "ERROR"
    And the task error has detail "viewId argument is required" and no arguments

  Scenario: Task errors are hidden without the get task errors activity
    When they run the "cacheGameViewDataTask" task
    Then the task completes with status "ERROR"
    And the task has no error

  Scenario: CACHE_GAME_VIEW_DATA_TASK fails when view does not exist
    When they run the "cacheGameViewDataTask" task with viewId "non-existent-view"
    Then the task completes with status "ERROR"

  Scenario: CACHE_GAME_VIEW_DATA_TASK warns with retryAfter when view was synced recently
    And a LOL view "test-lol-view" was recently synced
    When they run the "cacheGameViewDataTask" task with viewId "test-lol-view"
    Then the task completes with status "WARNING" and a retryAfter timestamp

  Scenario: An owner syncs their view with the view sync activity
    Given "sanxei" has a valid token with activities "run view sync task, get task"
    And a LOL view "test-lol-view" exists
    When they run the "cacheGameViewDataTask" task with viewId "test-lol-view"
    Then the task completes with status "SUCCESSFUL"

  Scenario: The sync of a view fails for someone who doesn't own it
    Given "olduser" has a valid token with activities "run view sync task, get task"
    And a LOL view "test-lol-view" exists
    When they run the "cacheGameViewDataTask" task with viewId "test-lol-view"
    Then the task completes with status "ERROR"

  Scenario: Whoever can run tasks syncs a view they don't own
    Given "olduser" has a valid token with activities "run task, get task"
    And a LOL view "test-lol-view" exists
    When they run the "cacheGameViewDataTask" task with viewId "test-lol-view"
    Then the task completes with status "SUCCESSFUL"

  Scenario: The view sync activity doesn't run other tasks
    Given "sanxei" has a valid token with activities "run view sync task"
    When they run the "cacheClearTask" task
    Then the response status is 403
