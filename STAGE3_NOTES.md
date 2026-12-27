1-  multi-tenancy means that many cafes can use the same app but each cafe can only see its own information, in my code : MembershipService.require(userId) finds which cafe the logged in user belongs to and FeedbackService uses that cafe's ID when reading or saving feedback

2- because 404 means "not found" it tells the user that the information they are looking for does not exist , while 403 means " access denied" it tells the user that this information exists but it belongs to someone else 

3-because hiding the button only changes what a user can see on the screen , someone can use technical tools and send an invite link directly without clicking a button , the backend must check if the person is an owner before creating an invite link 

4- firstly , the owner enters a staff member email then the app creats a random and hard to guess code called a token and puts it in the invite link, after that when the person uses the link, the backend checks the code, the invited email, whether 7 days have passed or not, and whether it was already used, finally If everything is valid, the person joins as a member, and the invitation is marked as used
We store a hash of the token so if someone steals the database they dont get usable invite links , When a link is opened, the backend hashes its token and looks for the matching saved hash

5- a removed member will be blocked on their next cafe request even if their login session still exists , in my code MembershipService.require(userId) in MembershipService.java checks their current membership in the database and returns 403 when it no longer exists

6- the migration kept all existing users and feedback
- Renamed it “Existing Cafe”
- Kept all the old accounts and comments
- Made the first created account the owner
- Made the other accounts staff members of that cafe 
 I choose this so nothing already saved get lost , new people signing up can create their own separate cafes

 7- in CafeIsolationIntegrationTest, the test listingAndLookupIgnoreBrowserCafeClaimsAndHideForeignIds creates feedback for cafes A and B and then checks that a user from cafe A: Sees only cafe A’s comments and gets 404 when trying to open cafe B’s comment
If the query forgot the cafe filter, cafe B’s feedback could appear, and the test would fail

Re-inviting removed staff: they log in and accept the new link using the same account, so their password and old feedback links stay unchanged. They remain blocked until they accept.
An account that already belongs to a cafe cannot accept another invitation. The backend checks this again when the link is accepted, so an older link cannot move someone to another cafe.
