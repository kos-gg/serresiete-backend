Feature: Sync

  Scenario: WOW sync caches entity data
    Given a "WOW" sync event is posted for "Sanxei" "Silvermoon" "eu"
    And a current WOW season exists in the database
    When the WOW sync subscription processes pending events
    Then the data cache contains a "WOW" entry for "Sanxei" "Silvermoon" "eu"

  Scenario: WOW sync tolerates a raiderIo cutoff failure and still caches entity data
    Given a "WOW" sync event is posted for "Sanxei" "Silvermoon" "eu"
    And a current WOW season exists in the database
    And the raiderIo cutoff API returns an error
    When the WOW sync subscription processes pending events
    Then the data cache contains a "WOW" entry for "Sanxei" "Silvermoon" "eu"

  Scenario: WOW Classic sync caches entity data
    Given a "WOW_CLASSIC" sync event is posted for "Sanxei" "Silvermoon" "eu"
    When the WOW HC sync subscription processes pending events
    Then the data cache contains a "WOW_CLASSIC" entry for "Sanxei" "Silvermoon" "eu"

  Scenario: WOW Classic sync marks a character of a view as dead when Blizzard returns 404
    Given a "WOW_CLASSIC" entity "Sanxei" on realm "Silvermoon" region "eu" exists with cached data "wowClassicEntity"
    And the Blizzard profile API returns 404
    And a WOW_CLASSIC view sync event is posted for "Sanxei" "Silvermoon" "eu"
    When the WOW HC sync subscription processes pending events
    Then "Sanxei" "Silvermoon" "eu" is marked as dead in the WOW_CLASSIC data cache

  Scenario: WOW Classic sync keeps an ERA character and its data when Blizzard returns 404
    Given a WOW_CLASSIC entity "Sanxei" on realm "Silvermoon" region "eu" in mode "ERA" exists with cached data "wowClassicEntity"
    And the Blizzard profile API returns 404
    And a WOW_CLASSIC sync event is posted for "Sanxei" "Silvermoon" "eu" in mode "ERA"
    When the WOW HC sync subscription processes pending events
    Then the WOW_CLASSIC data cache for "Sanxei" "Silvermoon" "eu" in mode "ERA" has not been updated

  Scenario: WOW Classic sync skips a character that is already dead
    Given a "WOW_CLASSIC" entity "Sanxei" on realm "Silvermoon" region "eu" exists with cached data "wowClassicDeadEntity"
    And a "WOW_CLASSIC" sync event is posted for "Sanxei" "Silvermoon" "eu"
    When the WOW HC sync subscription processes pending events
    Then the WOW_CLASSIC data cache for "Sanxei" "Silvermoon" "eu" has not been updated

  Scenario: LOL sync caches entity data
    Given a LOL sync event is posted for "GTP ZeroMVPs" "EUW"
    When the LOL sync subscription processes pending events
    Then the LOL data cache contains an entry for "GTP ZeroMVPs" "EUW"

  Scenario: WOW sync tolerates a raiderIo profile failure and still completes the operation
    Given a "WOW" entity "Sanxei" on realm "Silvermoon" region "eu" exists in the database
    And a "WOW" sync event is posted for "Sanxei" "Silvermoon" "eu"
    And a current WOW season exists in the database
    And the raiderIo profile API returns an error
    When the WOW sync subscription processes pending events
    Then a completed event is saved for the operation

  Scenario: WOW Forever sync caches entity data
    Given a "WOW_FOREVER" sync event is posted for "Sanxei" "Tarde" "eu"
    When the WOW_FOREVER sync subscription processes pending events
    Then the data cache contains a "WOW_FOREVER" entry for "Sanxei" "Tarde" "eu"
    And the WOW_FOREVER data cache for "Sanxei" "Tarde" "eu" has items and talents with icons
    And the WOW_FOREVER data cache for "Sanxei" "Tarde" "eu" has statistics and avatar
    And the WOW_FOREVER data cache for "Sanxei" "Tarde" "eu" has the pvp summary
    And the WOW_FOREVER data cache for "Sanxei" "Tarde" "eu" has professions with icons
    And the WOW_FOREVER media table stores the icons of "Sanxei" "Tarde" "eu"
    And the WOW_FOREVER item level Blizzard didn't send for "Sanxei" "Tarde" "eu" comes from Wowhead and is stored
    And a completed event is saved for the operation

  Scenario: WOW Forever sync tolerates a Blizzard profile failure and still completes the operation
    Given a WOW_FOREVER entity "Sanxei" with surname "Tarde" region "eu" exists in the database
    And a "WOW_FOREVER" sync event is posted for "Sanxei" "Tarde" "eu"
    And the Blizzard profile API returns an error
    When the WOW_FOREVER sync subscription processes pending events
    Then a completed event is saved for the operation
