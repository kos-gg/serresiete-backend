Feature: Views

  Background:
    Given "sanxei" exists in the database with role "admin"
    And "sanxei" has a valid token with activities "create a view, get own views, get own view, edit own view, delete own view, get operation status"

  Scenario Outline: User can create a view for each game
    Given a "<game>" entity already exists in the database
    When they create a "<game>" view with an existing and a new entity
    And the views subscription processes pending events
    And the sync subscription processes pending events
    Then GET "/api/views" returns 1 view
    And a completed event is saved for the operation
    And the resolved entities for the "<game>" view are persisted in the database

    Examples:
      | game        |
      | LOL         |
      | WOW         |
      | WOW_CLASSIC |
      | WOW_FOREVER |

  Scenario: Creating a second view for a guild whose view they already own is rejected
    Given a current WOW season exists in the database
    And a WOW guild roster is available from the Blizzard API
    When they create a WOW guild view for "Method"
    And the views subscription processes pending events
    And they create a second WOW guild view for "Method"
    Then the response status is 409
    And the response error code is "ALREADY_VIEW_OWNER"
    And the response detail is the first guild view id

  Scenario: Another user creating the view of a tracked guild joins it as one more owner
    Given a current WOW season exists in the database
    And a WOW guild roster is available from the Blizzard API
    And "eric" exists in the database with role "user"
    When they create a WOW guild view for "Method"
    And the views subscription processes pending events
    And "eric" has a valid token with activities "create a view, get own views, get own view, edit own view, delete own view, get operation status"
    And they create a second WOW guild view for "Method"
    Then the response status is 200
    And the operation is on the first guild view
    When the views subscription processes pending events
    Then a completed event is saved for the operation
    And the view is owned by "sanxei, eric"

  Scenario: A user can join a guild view with the group of its data
    Given a WOW guild view for "Method" owned by "sanxei"
    And "service" exists in the database with role "service"
    And "eric" exists in the database with role "user"
    And "service" has a valid token with activities "get view data"
    And they read the group of the guild view from its data
    And "eric" has a valid token with activities "create a view"
    When they create a WOW guild view with that group
    Then the response status is 200
    And the operation is on the first guild view
    When the views subscription processes pending events
    Then the view is owned by "sanxei, eric"

  Scenario: An owner leaving a guild view keeps it for the other owners
    Given a WOW guild view for "Method" owned by "sanxei, eric"
    When they DELETE the created view
    And the views subscription processes pending events
    Then a completed event is saved for the operation
    And the view is owned by "eric"

  Scenario: The guild view is deleted once all its owners have left
    Given a WOW guild view for "Method" owned by "sanxei, eric"
    When they DELETE the created view
    And the views subscription processes pending events
    And "eric" has a valid token with activities "create a view, get own views, get own view, edit own view, delete own view, get operation status"
    And they DELETE the created view
    And the views subscription processes pending events
    Then a completed event is saved for the operation
    And the guild view no longer exists

  Scenario: Deleting a user deletes the views only they own
    Given a WOW guild view for "Method" owned by "sanxei"
    When an admin deletes the user "sanxei"
    And the views subscription processes pending events
    Then the guild view no longer exists

  Scenario: A view still pending when its owner is deleted isn't created
    Given they create a "LOL" view
    When an admin deletes the user "sanxei"
    And the views subscription processes pending events
    Then GET "/api/views" returns 0 views
    When they GET the operation status
    Then the operation status is "FAILED"

  Scenario: Deleting a user takes them out of the shared views
    Given a WOW guild view for "Method" owned by "sanxei, eric"
    When an admin deletes the user "sanxei"
    And the views subscription processes pending events
    Then the view is owned by "eric"

  Scenario: User can create a WOW_FOREVER guild view from the guild roster
    When they create a WOW_FOREVER guild view for "TSALAB"
    And the views subscription processes pending events
    Then the WOW_FOREVER guild view has 27 members

  Scenario: Creating a second view for a WOW_FOREVER guild whose view they already own is rejected
    When they create a WOW_FOREVER guild view for "TSALAB"
    And the views subscription processes pending events
    And they create a second WOW_FOREVER guild view for "TSALAB"
    Then the response status is 409
    And the response error code is "ALREADY_VIEW_OWNER"
    And the response detail is the first guild view id

  Scenario: Creating a WOW_CLASSIC view without a mode is rejected
    When they create a WOW_CLASSIC view without a mode
    Then the response status is 400
    And the response error code is "CLASSIC_MODE_REQUIRED"

  Scenario: Creating a WOW_FOREVER guild view with a surname is rejected
    When they create a WOW_FOREVER guild view for "TSALAB" with surname "zugzug"
    Then the response status is 400

  Scenario: User can get their view by id
    When they create a "LOL" view
    And the views subscription processes pending events
    And the sync subscription processes pending events
    And they GET the created view
    Then the response status is 200
    And a completed event is saved for the operation

  Scenario: User can poll the operation status endpoint until it completes
    When they create a "LOL" view
    And the views subscription processes pending events
    And the sync subscription processes pending events
    And they GET the operation status
    Then the response status is 200
    And the operation status is "COMPLETED"

  Scenario: User can edit their view
    Given they have an existing "LOL" view
    When they edit the created view to be named "Updated View"
    And the views subscription processes pending events
    And the sync subscription processes pending events
    Then the response status is 200
    And a completed event is saved for the operation

  Scenario: User can patch their view
    Given they have an existing "LOL" view
    When they patch the created view to be named "Patched View"
    And the views subscription processes pending events
    And the sync subscription processes pending events
    Then the response status is 200
    And a completed event is saved for the operation

  Scenario: User can delete their view
    Given they have an existing "LOL" view
    When they DELETE the created view
    And the views subscription processes pending events
    Then the response status is 200
    And GET "/api/views" returns 0 views
    And a completed event is saved for the operation

  Scenario: A user can follow someone else's view
    Given they have an existing "LOL" view
    And "eric" exists in the database with role "user"
    And "eric" has a valid token with activities "get own views, follow views"
    When they follow the created view
    Then the response status is 204
    And GET "/api/views?followed=true" returns 1 view
    And GET "/api/views" returns 0 views

  Scenario: A user can unfollow a view they follow
    Given they have an existing "LOL" view
    And "eric" exists in the database with role "user"
    And "eric" has a valid token with activities "follow views"
    And they follow the created view
    And GET "/api/views?followed=true" returns 1 view
    When they unfollow the created view
    Then the response status is 204
    And GET "/api/views?followed=true" returns 0 views

  Scenario: Unfollowing a view they don't follow returns 404
    Given they have an existing "LOL" view
    And "eric" exists in the database with role "user"
    And "eric" has a valid token with activities "follow views"
    When they unfollow the created view
    Then the response status is 404
    And the response error code is "VIEW_NOT_FOLLOWED"

  Scenario: Followers lose a view when its owner deletes it
    Given they have an existing "LOL" view
    And "eric" exists in the database with role "user"
    And "eric" has a valid token with activities "follow views"
    And they follow the created view
    And GET "/api/views?followed=true" returns 1 view
    And "sanxei" has a valid token with activities "delete own view"
    When they DELETE the created view
    And the views subscription processes pending events
    And "eric" has a valid token with activities "follow views"
    Then GET "/api/views?followed=true" returns 0 views

  Scenario: A user invited to a view becomes one more of its owners
    Given they have an existing "LOL" view
    When they invite someone to the created view
    Then the response status is 200
    Given "eric" exists in the database with role "user"
    And "eric" has a valid token with activities "create a view, get own views"
    When they accept the invitation
    Then the response status is 200
    When the views subscription processes pending events
    Then a completed event is saved for the operation
    And GET "/api/views" returns 1 view
    And the view is owned by "sanxei, eric"

  Scenario: An invitation works only once
    Given they have an existing "LOL" view
    And they invite someone to the created view
    And "eric" exists in the database with role "user"
    And "eric" has a valid token with activities "create a view"
    And they accept the invitation
    And "kakoshi" exists in the database with role "user"
    And "kakoshi" has a valid token with activities "create a view"
    When they accept the invitation
    Then the response status is 404
    And the response error code is "INVITATION_NOT_VALID"

  Scenario: An owner leaving a view keeps it for the other owners
    Given they have an existing "LOL" view
    And they invite someone to the created view
    And "eric" exists in the database with role "user"
    And "eric" has a valid token with activities "create a view, delete own view"
    And they accept the invitation
    And the views subscription processes pending events
    When they DELETE the created view
    And the views subscription processes pending events
    Then a completed event is saved for the operation
    And the view is owned by "sanxei"

  Scenario: A guild view can't be shared with an invitation
    Given a WOW guild view for "Method" owned by "sanxei"
    When they invite someone to the created view
    Then the response status is 400
    And the response error code is "GUILD_VIEW_NOT_INVITABLE"

  Scenario: Deleting a non-existent view returns 404
    When they request DELETE "/api/views/non-existent-id"
    Then the response status is 404

  Scenario: Unauthenticated request to create a view is rejected
    Given the request has no authentication
    When they create a "LOL" view
    Then the response status is 401

  Scenario: User without permission to create a view gets 403
    Given "sanxei" has a valid token with activities "get own views"
    When they create a "LOL" view
    Then the response status is 403

  Scenario: Editing a non-existent view returns 404
    When they edit a view at "/api/views/non-existent-id" to be named "Updated View"
    Then the response status is 404

  Scenario: Getting a non-existent view returns 404
    When they request GET "/api/views/non-existent-id"
    Then the response status is 404
