# SocialCircle — Docker practice
Original Java web application, Maven WAR, Tomcat 10.1, MySQL 8.4.
Features: register/sign in, feed, create/delete own posts, like/unlike, comment, and view your own profile.

## Docker Compose — recommended
From project root (Docker Engine and Compose plugin installed):
```bash
docker compose config
docker compose up -d --build
docker compose ps
docker compose logs -f application
```
Open http://localhost:1111 (or http://EC2-PUBLIC-IP:1111 for EC2; restrict port 1111 to your IP).
Register an account first. Test health with curl http://localhost:1111/app/health.
```bash
docker compose down
```
The named dbdata volume preserves accounts and posts. Do not add -v unless intentionally deleting project data. The database is only reachable on the internal Compose network.
Set DB_PASSWORD and DB_ROOT_PASSWORD in your shell before your first deployment to customize the demo database credentials. They do not change existing MySQL users on an initialized volume.

## Single-stage build (requires Java 17 and Maven)
```bash
mvn clean package
docker build -f Docker-app/Dockerfile -t social-media-app:single .
```
The single-stage build expects target/social-media.war.

## Multi-stage build (only Docker needed)
```bash
docker build -f Docker-app/multistage/Dockerfile -t social-media-app:multi .
docker build -t social-media-db:1.0 Docker-db
```
Compose uses the multi-stage Dockerfile. Both Dockerfiles accept the repository root build context.
For learning use only: HTTP and sample database password defaults; use TLS and secure secret management for any public deployment.
No Kubernetes manifests, Jenkins or Terraform are included. Networking uses ordinary Compose bridge networking, not Swarm overlay.
