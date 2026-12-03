# Student Management System

A web-based Student Management System built using Spring Boot, designed to simplify student record management through a responsive user interface and RESTful APIs.

Developed collaboratively by **Team 36** using a feature-branch-based Git workflow.

## Features

- Add new student records.
- View all registered students.
- Delete student records.
- Frontend and backend input validation.
- RESTful API architecture.
- Spring Security integration.
- Database integration using Spring Data JPA.
- User-friendly web interface.
- Proper HTTP response handling.

## Technology Stack

| Component | Technology |
|---|---|
| Programming Language | Java |
| Backend | Spring Boot 3.5.0 |
| Security | Spring Security |
| ORM | Hibernate |
| Database Access | Spring Data JPA |
| Database | H2 Database |
| Template Engine | Thymeleaf |
| Frontend | HTML, CSS, JavaScript |
| Build Tool | Maven |
| Version Control | Git and GitHub |
| API Testing | cURL and PowerShell |

## System Architecture

```text
User
  |
  v
Frontend (HTML, CSS, JavaScript)
  |
  v
Spring Security Filter Chain
  |
  v
Student Controller
  |
  v
Student Service
  |
  v
Student Repository
  |
  v
H2 Database
```

The application follows a layered architecture that separates presentation, business logic, security, and database operations.

## Project Structure

```text
Team36/
├── src/
│   └── main/
│       ├── java/com/team/student/
│       │   ├── authentication/
│       │   │   └── SecurityConfig.java
│       │   ├── backend/
│       │   │   ├── StudentController.java
│       │   │   └── StudentService.java
│       │   ├── database/
│       │   │   ├── Student.java
│       │   │   └── StudentRepository.java
│       │   ├── frontend/
│       │   │   └── HomeController.java
│       │   └── StudentManagementApplication.java
│       └── resources/
│           ├── static/
│           │   ├── css/style.css
│           │   └── js/app.js
│           ├── templates/index.html
│           └── application.properties
├── .gitignore
├── pom.xml
└── README.md
```

## REST API Endpoints

| Method | Endpoint | Description | Success Status |
|---|---|---|---|
| GET | `/api/students` | Retrieve all students | 200 |
| POST | `/api/students` | Create a student | 201 |
| DELETE | `/api/students/{id}` | Delete a student | 204 |

### Sample Student Request

```json
{
    "name": "Test Student",
    "email": "test@example.com",
    "course": "B.Tech CSE"
}
```

## Input Validation

The application implements frontend and backend validation.

- Student name must not be blank.
- Email must not be blank.
- Email must have a valid format.
- Course must not be blank.
- Invalid API requests return HTTP 400 Bad Request.

Backend validation is implemented using Jakarta Bean Validation annotations.

## Installation and Setup

### Prerequisites

- Compatible Java JDK (tested with Java 24)
- Apache Maven
- Git
- Web browser

### Clone the Repository

```bash
git clone https://github.com/meenakshi930/Team36.git
cd Team36
```

### Build the Project

```bash
mvn clean install
```

### Run the Application

```bash
mvn spring-boot:run
```

Open the application in your browser:

```text
http://localhost:8080
```

## Testing and Verification

The application was manually tested after integrating all project modules.

| Test Case | Expected Result | Actual Result | Status |
|---|---|---|---|
| Create valid student | HTTP 201 | HTTP 201 | Passed |
| Retrieve students | HTTP 200 | HTTP 200 | Passed |
| Submit missing fields | HTTP 400 | HTTP 400 | Passed |
| Submit invalid email | HTTP 400 | HTTP 400 | Passed |
| Delete student | HTTP 204 | HTTP 204 | Passed |
| Verify student deletion | Empty list | Empty list | Passed |
| Frontend required fields | Input rejected | Input rejected | Passed |
| Frontend email validation | Invalid email rejected | Invalid email rejected | Passed |

All listed manual test cases passed successfully.

## Team Collaboration

The project was developed by four team members with responsibilities divided across:

- Authentication and security configuration.
- Database and repository management.
- Frontend development.
- Backend functionality and API development.

Individual contributions were maintained in separate Git branches and integrated through pull requests.

The integration branch was used to configure shared dependencies, resolve integration issues, and verify application functionality.

## Current Limitations

- The H2 database operates in memory, so records reset when the application restarts.
- Student API endpoints are publicly accessible.
- User login and role-based authorization are not implemented.
- Student record updates are not currently supported.
- Automated tests are not currently implemented.

## Future Enhancements

- Student record update functionality.
- Persistent MySQL or PostgreSQL database.
- User authentication and role-based authorization.
- Student search and filtering.
- Pagination and sorting.
- Admin dashboard.
- Automated unit and integration testing.
- Cloud deployment.

## Repository

https://github.com/meenakshi930/Team36

---

**Developed by Team 36**

Built with Java, Spring Boot, and collaborative software engineering practices.