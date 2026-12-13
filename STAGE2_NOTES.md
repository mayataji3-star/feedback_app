In thid stage I added accounts and secure login to the feedback board, so users must log in and each new comment records who added it

1- we store passwords hash so the database doesnt contain anyone actual password , BCrypt was used instead of a basic hash because it adds two protections : the same password produces different stored hashes for different users and attackers need much more time to try millions of password guesses

2- first you type your email and password into the angular login page and click log in , anguler sends them to the java backend along with the CSRF(security code that helps stop another website from making your browser perform actions) the backend finds your account in the database using your email , BCrypt checks your password against the stored password hash. If it doesn’t match, you see “Email or password is incorrect” and if it matches the backend creates a session (a record on the server saying you’re logged in) , then the browser receives a session cookie like a temprorary pass , after that angular opens the feedback page and the page requests the saved feedbacks, the browser automatically sends the session cookie, so the backend recognises you and returns the comments , You now see the feedback board, your email and the logout button.


3- a session cookie is a temporary login pass stored in the browser , when u log in with your email and password the backend creates a session and remembers "Session ABC123 belongs to XXX” and it gives the browser a cookie containing ABC123 , on the next request the browser automatically sends that cookie , the backend looks up ABC123 and knows its you 

4- If the app says “Email not found,” someone could try lots of emails and learn who is register , edShowing “Email or password is incorrect” in both cases keeps that information private so attackers cant discover which emails have accounts , The sign-up page still says “This email already exists.” This helps users know they should log in instead, but it also lets other people check whether an email has an account. I chose to keep the clearer message for this stage

5- CSRF is Cross-Site Request Forgery , its when a malicious website tricks the browser into doing something in the app where youre logged in without your permission , in my app Spring Security provides a security token, and Angular automatically sends it back with actions such as saving feedback. The backend checks the token before allowing the action

6-The feedback author is taken from the session because it identifies the logged in user , Data sent by the browser can be changed, so trusting it could let someone add feedback under another user’s nam

7-The sign up test in AuthIntegrationTest, It creates an account, reads the saved password value from the database, and checks that it is a BCrypt hash rather than the original password, If the password were stored in plain text, the test would fail 

I kept FeedbackAuthenticationFilter to make sure logged-out feedback requests return 401. Without it, Spring Security could return 403 first because the CSRF token is missing. Logged-in requests still go through the normal CSRF checks.