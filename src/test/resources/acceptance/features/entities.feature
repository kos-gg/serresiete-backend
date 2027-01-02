Feature: Entities

  Background:
    Given "sanxei" exists in the database with role "admin"
    And "sanxei" has a valid token with activities "search entity, check entities exist"

  Scenario: Searching for an unknown WOW entity queues it for sync
    When they search for a "WOW" entity "Sanxei" on realm "Silvermoon" region "eu"
    Then the response status is 200
    And the response data is null
    And the response contains an operation
    And a sync event exists for "WOW" entity "sanxei" on realm "Silvermoon" region "eu"

  Scenario: Searching for a WOW entity with cached data returns the data
    Given a "WOW" entity "Sanxei" on realm "Silvermoon" region "eu" exists with cached data "wowEntity"
    When they search for a "WOW" entity "Sanxei" on realm "Silvermoon" region "eu"
    Then the response status is 200
    And the response data is a valid WOW entity
    And the operation is null

  Scenario: Searching for an unknown WOW_CLASSIC entity queues it for sync in the requested mode
    When they search for a WOW_CLASSIC entity "Sanxei" on realm "Silvermoon" region "eu" in mode "ANNIVERSARY"
    Then the response status is 200
    And the response data is null
    And the response contains an operation
    And a sync event exists for WOW_CLASSIC entity "sanxei" on realm "Silvermoon" region "eu" in mode "ANNIVERSARY"

  Scenario: Searching for a WOW_CLASSIC entity without a mode is a bad request
    When they search for a "WOW_CLASSIC" entity "Sanxei" on realm "Silvermoon" region "eu"
    Then the response status is 400

  Scenario: Searching for an unknown LOL entity queues it for sync
    When they search for a "LOL" entity "GTP ZeroMVPs" with tag "EUW"
    Then the response status is 200
    And the response data is null
    And the response contains an operation

  Scenario: Searching for a LOL entity with cached data returns the data
    Given a LOL entity "GTP ZeroMVPs" with tag "EUW" exists with cached data "lolEntity"
    When they search for a "LOL" entity "GTP ZeroMVPs" with tag "EUW"
    Then the response status is 200
    And the response data is a valid LOL entity
    And the operation is null

  Scenario: Checking existence of a batch of WOW entities splits them into exist, nonExisting and unchecked
    When they check existence of "WOW" entities:
      | name              | realm      | region |
      | Sanxei            | Silvermoon | eu     |
      | NonExistentEntity | Silvermoon | eu     |
      | UncheckedEntity   | Silvermoon | eu     |
    Then the response status is 200
    And "sanxei" is in the "exist" bucket
    And "nonexistententity" is in the "nonExisting" bucket
    And "uncheckedentity" is in the "unchecked" bucket

  Scenario: Checking existence of a WOW guild returns its payload when it exists
    Given a WOW guild roster is available from the Blizzard API
    When they check existence of guild "Method" on realm "twisting-nether" region "eu"
    Then the response status is 200
    And the guild exists in the response

  Scenario: Checking existence of a WOW_FOREVER guild without realm returns its payload
    When they check existence of WOW_FOREVER guild "TSALAB" region "eu"
    Then the response status is 200
    And the guild exists in the response

  Scenario: Checking existence of a WOW guild as a group returns it under group
    Given a WOW guild roster is available from the Blizzard API
    When they check existence of WOW group "Method" on realm "twisting-nether" region "eu"
    Then the response status is 200
    And the group exists in the response

  Scenario: Searching for an unknown WOW_FOREVER entity queues it for sync
    When they search for a WOW_FOREVER entity "Sanxei" with surname "Tarde" region "eu"
    Then the response status is 200
    And the response data is null
    And the response contains an operation
    And a sync event exists for WOW_FOREVER entity "sanxei" with surname "tarde" region "eu"

  Scenario: Searching for a WOW_FOREVER entity with cached data returns the data
    Given a WOW_FOREVER entity "Sanxei" with surname "Tarde" region "eu" exists with cached data "wowForeverEntity"
    When they search for a WOW_FOREVER entity "Sanxei" with surname "Tarde" region "eu"
    Then the response status is 200
    And the response data is a valid WOW_FOREVER entity
    And the operation is null

  Scenario: Checking existence of a batch of WOW_FOREVER entities splits them into exist, nonExisting and unchecked
    When they check existence of "WOW_FOREVER" entities:
      | name              | surname | region |
      | Sanxei            | Tarde   | eu     |
      | NonExistentEntity | Tarde   | eu     |
      | UncheckedEntity   | Tarde   | eu     |
    Then the response status is 200
    And "sanxei" is in the "exist" bucket
    And "nonexistententity" is in the "nonExisting" bucket
    And "uncheckedentity" is in the "unchecked" bucket

  Scenario: Listing tracked entities returns never cached entities first
    Given "sanxei" has a valid token with activities "get any entities"
    And a "WOW" entity "Sanxei" on realm "Silvermoon" region "eu" exists with cached data "wowEntity"
    And a "WOW" entity "Kakarona" on realm "Silvermoon" region "eu" exists in the database
    When they list tracked entities with query "game=wow&include=metadata"
    Then the response status is 200
    And the tracked entities are "kakarona, sanxei"
    And the tracked entity "kakarona" has no lastCachedAt
    And the tracked entity "sanxei" has a lastCachedAt
    And the tracked entities total count is 2

  Scenario: Listing tracked entities without the activity is forbidden
    When they list tracked entities with query "game=wow"
    Then the response status is 403
    And the response error code is "FORBIDDEN"

  Scenario: Listing tracked entities without game is an invalid query parameter
    Given "sanxei" has a valid token with activities "get any entities"
    When they list tracked entities with query "include=metadata"
    Then the response status is 400
    And the response error code is "INVALID_QUERY_PARAMETER"

  Scenario: Deleting a tracked entity that no view uses removes it from the tracked entities
    Given "sanxei" has a valid token with activities "delete any entity, get any entities"
    And a "WOW" entity "Sanxei" on realm "Silvermoon" region "eu" exists with cached data "wowEntity"
    And a "WOW" entity "Kakarona" on realm "Silvermoon" region "eu" exists in the database
    When they delete the "WOW" entity "sanxei"
    Then the response status is 204
    When they list tracked entities with query "game=wow"
    Then the response status is 200
    And the tracked entities are "kakarona"

  Scenario: Deleting a tracked entity used by a view is a conflict
    Given "sanxei" has a valid token with activities "delete any entity"
    And a "WOW" entity "Sanxei" on realm "Silvermoon" region "eu" exists in the database
    And the "WOW" entity "sanxei" is used by a view
    When they delete the "WOW" entity "sanxei"
    Then the response status is 409
    And the response error code is "ENTITY_IN_USE"

  Scenario: Deleting a tracked entity without the activity is forbidden
    Given a "WOW" entity "Sanxei" on realm "Silvermoon" region "eu" exists in the database
    When they delete the "WOW" entity "sanxei"
    Then the response status is 403
    And the response error code is "FORBIDDEN"

  Scenario: A character that isn't saved is synced on demand and can then be found
    When they look up WOW entities starting with "sa"
    Then the entities found are ""
    When they sync the WOW entity "Sanxei" on realm "silvermoon" region "eu"
    Then the response status is 200
    And the response data is a valid WOW entity
    When they ask for the saved data of the WOW entity "Sanxei" on realm "silvermoon" region "eu"
    Then the response status is 200
    And the response data is a valid WOW entity
    When they look up WOW entities starting with "sa"
    Then the entities found are "sanxei"
    And every entity found has a summary with "class, score"

  Scenario: A WOW_FOREVER character that isn't saved is synced on demand and can then be found by its surname
    When they sync the WOW_FOREVER entity "Sanxei" with surname "Tarde" region "eu"
    Then the response status is 200
    And the response data is a valid WOW_FOREVER entity
    When they look up WOW_FOREVER entities starting with "sanxei ta"
    Then the entities found are "sanxei"
    And every entity found has a summary with "characterClass, level, ruleset"
    When they look up WOW_FOREVER entities starting with "sanxei pr"
    Then the entities found are ""

  Scenario: Syncing a WOW_FOREVER character without its surname is a bad request
    When they sync the WOW_FOREVER entity "Sanxei" with surname "" region "eu"
    Then the response status is 400
    And the response error code is "MISSING_SURNAME"

  Scenario: Syncing a renamed character renames the saved one
    When they sync the WOW entity "Sanxei" on realm "silvermoon" region "eu"
    And they sync the WOW entity "Sanxeinew" on realm "silvermoon" region "eu"
    Then the response status is 200
    When they look up WOW entities starting with "sa"
    Then the entities found are "sanxeinew"

  Scenario: Syncing a character that doesn't exist is not found
    When they sync the WOW entity "NonExistentEntity" on realm "silvermoon" region "eu"
    Then the response status is 404
    And the response error code is "NOT_FOUND"

  Scenario: Syncing a character when Blizzard fails is not reported as not found
    When they sync the WOW entity "UncheckedEntity" on realm "silvermoon" region "eu"
    Then the response status is 503
    And the response error code is "THIRD_PARTY_UNAVAILABLE"
