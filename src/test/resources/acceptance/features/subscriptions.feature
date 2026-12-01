Feature: Event subscriptions

  Scenario: Admins see where a failed subscription is stopped
    Given "sanxei" has a valid token with activities "get event subscriptions"
    And the "views" subscription failed with "Read timed out" at the next event
    When they get the event subscriptions
    Then the response status is 200
    And the "views" subscription is "FAILED" with error "Read timed out", 1 pending event and the failed event next
    And the "entities" subscription has no error

  Scenario: Admins retry a failed subscription
    Given "sanxei" has a valid token with activities "manage event subscriptions"
    And the "views" subscription failed with "Read timed out" at the next event
    When they retry the "views" subscription
    Then the response status is 204
    And the "views" subscription is "WAITING" before the failed event

  Scenario: Admins skip the event a failed subscription is stopped at
    Given "sanxei" has a valid token with activities "manage event subscriptions"
    And the "views" subscription failed with "Read timed out" at the next event
    When they skip the failed event of the "views" subscription
    Then the response status is 204
    And the "views" subscription is "WAITING" after the failed event
    And the failed event's operation has failed with "Skipped manually by sanxei: Read timed out"

  Scenario: Skipping an event the subscription is not stopped at is a conflict
    Given "sanxei" has a valid token with activities "manage event subscriptions"
    And the "views" subscription failed with "Read timed out" at the next event
    When they skip event 999 of the "views" subscription
    Then the response status is 409
    And the response error code is "SUBSCRIPTION_EVENT_MISMATCH"

  Scenario: Retrying a subscription that is not failed is a conflict
    Given "sanxei" has a valid token with activities "manage event subscriptions"
    When they retry the "views" subscription
    Then the response status is 409
    And the response error code is "SUBSCRIPTION_NOT_FAILED"

  Scenario: Retrying an unknown subscription is not found
    Given "sanxei" has a valid token with activities "manage event subscriptions"
    When they retry the "unknown" subscription
    Then the response status is 404
    And the response error code is "NOT_FOUND"

  Scenario: Skipping without saying which event is a bad request
    Given "sanxei" has a valid token with activities "manage event subscriptions"
    And the "views" subscription failed with "Read timed out" at the next event
    When they skip an event of the "views" subscription without saying which
    Then the response status is 400
    And the response error code is "BAD_REQUEST"

  Scenario: Skipping without a body is a bad request
    Given "sanxei" has a valid token with activities "manage event subscriptions"
    And the "views" subscription failed with "Read timed out" at the next event
    When they skip an event of the "views" subscription without a body
    Then the response status is 400
    And the response error code is "BAD_REQUEST"

  Scenario: Users without the manage activity can't retry a subscription
    Given "sanxei" has a valid token with activities "get event subscriptions"
    And the "views" subscription failed with "Read timed out" at the next event
    When they retry the "views" subscription
    Then the response status is 403
