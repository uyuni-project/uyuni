I want to migrate the page "account/UserDetails.do" from struts to the new framework with react and spark.
This page is used to display and edit the user's personal details, such as name, email, and password.

The first step is to create a new React component for the UserDetails page.
Create new structure for the web page in the "web/html/src/manager/account" directory and create a subfolder called "UserDetails" to keep the files organized.

Then, we will need to create a new route for this page in the React Router configuration.
The route should be "/account/user-details" and it should render the UserDetails component.
The UI must be the same as the one present in the struts page to ensure a consistent user experience.

The spark controller for this page will be responsible for handling the GET and POST requests to display and update the user's details.
Create a new file called "UserDetailsController.java" in the "java/code/src/com/suse/manager/webui/controllers/account" directory.
In the UserDetailsController, we will need to implement the logic to retrieve and update the user's details from the database and return them to the React component for display.
The business logic must be the same as present in the struts action "UserDetailsAction.java" to ensure that the data is consistent and accurate.

Once the React component and the spark controller are implemented, we will need to test the functionality to ensure that the user's details can be displayed and updated correctly.
For that add any needed unit tests for the controller and component.

Finally, we will need to update any relevant links or navigation in the application to point to the new UserDetails page, and remove any references to the old struts action.

Take as inspiration the admin pages at "java/code/src/com/suse/manager/webui/controllers/admin" and "web/html/src/manager/admin"
