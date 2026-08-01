# Road-Is-Taken
Road Is Taken is an AI-powered personalized learning roadmap generator that helps developers learn new technologies through structured, interactive learning paths. Instead of providing static tutorials, it uses Groq AI to generate Directed Acyclic Graph (DAG) based roadmaps tailored to a user’s learning goal or existing skills.
 # Features

1. Smart Topic-Based Roadmap

Generate a personalized learning roadmap for any technology or domain.

Examples:

* Java Backend Development
* Data Science
* Full Stack Development
* AI Engineering

The AI generates:

* Learning topics
* Dependencies between topics
* Learning resources
* Estimated learning time
* Project ideas
  ⸻
  2. Resume-Based Roadmap

Upload your resume (PDF).

The system:

* Extracts resume text using Apache PDFBox
* Identifies your existing skills
* Compares them with your target role
* Detects skill gaps
* Generates a personalized roadmap

⸻

3. AI Powered Learning

Uses Groq AI as an Engineering Mentor.

The AI:

* Breaks large domains into smaller concepts
* Creates prerequisite relationships
* Generates descriptions
* Suggests learning resources
* Recommends project ideas

⸻

4. Interactive Roadmap

Powered by React Flow.

Features include:

* Interactive DAG visualization
* Locked topics
* Pending topics
* Completed topics
* Zoom & Pan
* MiniMap
* Auto-layout using Dagre

⸻

5. Authentication

* User Registration
* Login
* JWT Authentication
* Secure Cookie-based Authentication
  Tech Stack

Frontend

* React.js (Vite)
* Tailwind CSS
* React Flow
* Dagre
* Axios
* Framer Motion
* Lucide React

⸻

Backend

* Java 21
* Spring Boot
* Spring Web
* Spring Data MongoDB
* MongoDB
* JWT (JJWT)
* Apache PDFBox
* Groq AI API
* Lombok
* Maven

⸻

DSA Concepts Used

* Directed Acyclic Graph (DAG)
* Topological Dependencies
* Graph Traversal
* HashMap
* ArrayList
* Linear Search
