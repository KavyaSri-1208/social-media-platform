package com.kavya.social;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.*;
import java.sql.*;
import java.security.*;
import java.util.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;

public class SocialServlet extends HttpServlet {
    private static final SecureRandom RNG = new SecureRandom();
    private String env(String key, String fallback) { return System.getenv().getOrDefault(key, fallback); }
    @Override public void init() throws ServletException {
        try { Class.forName("com.mysql.cj.jdbc.Driver"); }
        catch (ClassNotFoundException e) { throw new ServletException("MySQL driver is missing", e); }
    }
    private Connection db() throws SQLException {
        return DriverManager.getConnection("jdbc:mysql://" + env("DB_HOST","localhost") + ":" + env("DB_PORT","3306") + "/" + env("DB_NAME","socialdb") + "?sslMode=DISABLED&allowPublicKeyRetrieval=true&serverTimezone=UTC", env("DB_USER","socialapp"), env("DB_PASSWORD","social-local-demo"));
    }
    private String esc(Object v) { return Objects.toString(v,"").replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;"); }
    private String param(HttpServletRequest r,String k) { return Objects.toString(r.getParameter(k),""); }
    private Long uid(HttpServletRequest r) { return (Long)r.getSession().getAttribute("uid"); }
    private String csrf(HttpServletRequest r) {
        HttpSession s=r.getSession(); String t=(String)s.getAttribute("csrf");
        if(t==null){ byte[] b=new byte[24]; RNG.nextBytes(b); t=Base64.getUrlEncoder().withoutPadding().encodeToString(b); s.setAttribute("csrf",t); } return t;
    }
    private String token(HttpServletRequest r){return "<input type='hidden' name='csrf' value='"+esc(csrf(r))+"'>";}
    private String form(HttpServletRequest r,String action){return "<form method='post' action='"+esc(r.getContextPath()+"/app/"+action)+"'>"+token(r);}
    private String hidden(String k,long v){return "<input type='hidden' name='"+k+"' value='"+v+"'>";}
    private void redirect(HttpServletRequest r,HttpServletResponse s,String p)throws IOException{s.sendRedirect(r.getContextPath()+"/app/"+p);}
    private String hash(String pass,byte[] salt)throws Exception{
        PBEKeySpec spec=new PBEKeySpec(pass.toCharArray(),salt,210000,256);
        try{return Base64.getEncoder().encodeToString(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded());}finally{spec.clearPassword();}
    }
    private String newHash(String pass)throws Exception{byte[] salt=new byte[16];RNG.nextBytes(salt);return Base64.getEncoder().encodeToString(salt)+":"+hash(pass,salt);}
    private boolean check(String pass,String value)throws Exception{
        String[] parts=value.split(":",2);
        return MessageDigest.isEqual(hash(pass,Base64.getDecoder().decode(parts[0])).getBytes(StandardCharsets.UTF_8), parts[1].getBytes(StandardCharsets.UTF_8));
    }
    private void page(HttpServletRequest r,HttpServletResponse s,String title,String body)throws IOException{
        s.setContentType("text/html;charset=UTF-8");s.setHeader("X-Content-Type-Options","nosniff");s.setHeader("Cache-Control","no-store");s.setHeader("Content-Security-Policy","default-src 'self'; frame-ancestors 'none'; form-action 'self'; base-uri 'self'");
        String base=r.getContextPath()+"/app/";
        String nav=uid(r)==null?"<a href='"+base+"login'>Sign in</a><a href='"+base+"register'>Join</a>":"<a href='"+base+"feed'>Feed</a><a href='"+base+"profile'>Profile</a>"+form(r,"logout")+"<button class='ghost'>Sign out</button></form>";
        s.getWriter().print("<!doctype html><html lang='en'><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'><title>"+esc(title)+" | SocialCircle</title><link rel='stylesheet' href='"+r.getContextPath()+"/assets/style.css'></head><body><header><a class='brand' href='"+base+"feed'>SocialCircle</a><nav>"+nav+"</nav></header><main>"+body+"</main><footer>SocialCircle · Docker learning project</footer></body></html>");
    }
    private String notice(HttpServletRequest r){String n=(String)r.getSession().getAttribute("notice");r.getSession().removeAttribute("notice");return n==null?"":"<p class='error'>"+esc(n)+"</p>";}
    private void flash(HttpServletRequest r,String message){r.getSession().setAttribute("notice",message);}
    private void authPage(HttpServletRequest r,HttpServletResponse s,boolean register)throws IOException{
        String title=register?"Join your circle":"Welcome back";
        String fields=register?"<label for='display'>Display name</label><input id='display' name='display' required maxlength='80' autocomplete='name'>":"";
        page(r,s,title,"<div class='hero'><h1>"+title+"</h1><p class='muted'>Share moments and connect with your community.</p></div><section class='card'>"+notice(r)+form(r,register?"register":"login")+fields+"<label for='username'>Username</label><input id='username' name='username' required minlength='3' maxlength='32' autocomplete='username'><label for='password'>Password</label><input id='password' name='password' type='password' required "+(register?"minlength='8' autocomplete='new-password'":"autocomplete='current-password'")+" maxlength='128'><div class='row'><button>"+(register?"Create account":"Sign in")+"</button><a href='"+r.getContextPath()+"/app/"+(register?"login":"register")+"'>"+(register?"Already registered?":"Create an account")+"</a></div></form></section>");
    }
    @Override protected void doGet(HttpServletRequest r,HttpServletResponse s)throws IOException{
        String path=Objects.toString(r.getPathInfo(),"/feed");
        if(path.equals("/health")){try(Connection c=db();Statement st=c.createStatement();ResultSet rs=st.executeQuery("SELECT 1")){s.setContentType("text/plain");s.getWriter().print("OK");}catch(SQLException e){s.sendError(503,"Database unavailable");}return;}
        if(path.equals("/login")||path.equals("/register")){if(uid(r)!=null){redirect(r,s,"feed");return;}authPage(r,s,path.equals("/register"));return;}
        if(uid(r)==null){redirect(r,s,"login");return;}
        if(!path.equals("/feed")&&!path.equals("/profile")&&!path.equals("/")){s.sendError(404);return;}
        try{feed(r,s,path.equals("/profile"));}catch(SQLException e){getServletContext().log("Feed database error",e);s.sendError(503,"Database unavailable");}
    }
    private void feed(HttpServletRequest r,HttpServletResponse s,boolean profile)throws SQLException,IOException{
        long me=uid(r);StringBuilder b=new StringBuilder();
        try(Connection c=db()){
            try(PreparedStatement q=c.prepareStatement("SELECT display_name,username FROM users WHERE id=?")){
                q.setLong(1,me);try(ResultSet rs=q.executeQuery()){if(!rs.next()){r.getSession().invalidate();redirect(r,s,"login");return;}
                    b.append("<div class='hero'><h1>").append(profile?esc(rs.getString(1)):"Your feed").append("</h1><p class='muted'>").append(profile?"@"+esc(rs.getString(2)):"Good to see you, "+esc(rs.getString(1))+".").append("</p></div>");
                }
            }
            b.append(notice(r));
            if(!profile)b.append("<section class='card'><h2>Share a moment</h2>").append(form(r,"post")).append("<label for='body'>What's on your mind?</label><textarea id='body' name='body' required maxlength='1500' placeholder='Write something...'></textarea><div class='row'><button>Publish post</button></div></form></section>");
            String sql="SELECT p.id,p.user_id,p.body,p.created_at,u.display_name,u.username,(SELECT COUNT(*) FROM likes l WHERE l.post_id=p.id) AS total,EXISTS(SELECT 1 FROM likes l WHERE l.post_id=p.id AND l.user_id=?) AS liked FROM posts p JOIN users u ON p.user_id=u.id "+(profile?"WHERE p.user_id=? ":"")+"ORDER BY p.created_at DESC,p.id DESC LIMIT 100";
            try(PreparedStatement q=c.prepareStatement(sql)){q.setLong(1,me);if(profile)q.setLong(2,me);try(ResultSet rs=q.executeQuery()){boolean any=false;while(rs.next()){
                any=true;long id=rs.getLong("id");String name=rs.getString("display_name");
                b.append("<article class='card'><div class='row'><div class='avatar'>").append(esc(name.substring(0,1).toUpperCase(Locale.ROOT))).append("</div><div><strong>").append(esc(name)).append("</strong><br><small>@").append(esc(rs.getString("username"))).append(" · ").append(esc(rs.getTimestamp("created_at"))).append(" UTC</small></div></div><p class='post'>").append(esc(rs.getString("body"))).append("</p><div class='row'>");
                b.append(form(r,"like")).append(hidden("id",id)).append("<button class='ghost'>").append(rs.getBoolean("liked")?"Unlike":"Like").append(" · ").append(rs.getLong("total")).append("</button></form>");
                if(rs.getLong("user_id")==me)b.append(form(r,"delete")).append(hidden("id",id)).append("<button class='danger'>Delete</button></form>");
                b.append("</div>");
                try(PreparedStatement cq=c.prepareStatement("SELECT c.body,u.display_name FROM comments c JOIN users u ON c.user_id=u.id WHERE c.post_id=? ORDER BY c.id LIMIT 50")){cq.setLong(1,id);try(ResultSet cr=cq.executeQuery()){while(cr.next())b.append("<div class='comment'><strong>").append(esc(cr.getString(2))).append("</strong> · ").append(esc(cr.getString(1))).append("</div>");}}
                b.append(form(r,"comment")).append(hidden("id",id)).append("<div class='comment-form'><input name='body' aria-label='Write a comment' placeholder='Write a comment...' maxlength='500' required><button>Reply</button></div></form></article>");
            }if(!any)b.append("<div class='card empty'>No posts yet. Share the first moment!</div>");}}
        }
        page(r,s,profile?"My profile":"Feed",b.toString());
    }
    private int update(Connection c,String sql,Object... args)throws SQLException{
        try(PreparedStatement s=c.prepareStatement(sql)){for(int i=0;i<args.length;i++)s.setObject(i+1,args[i]);return s.executeUpdate();}
    }
    @Override protected void doPost(HttpServletRequest r,HttpServletResponse s)throws IOException{
        r.setCharacterEncoding("UTF-8");String path=Objects.toString(r.getPathInfo(),"");
        if(!MessageDigest.isEqual(csrf(r).getBytes(StandardCharsets.UTF_8),param(r,"csrf").getBytes(StandardCharsets.UTF_8))){s.sendError(403,"Invalid form token");return;}
        if(path.equals("/logout")){r.getSession().invalidate();redirect(r,s,"login");return;}
        try(Connection c=db()){
            String user=param(r,"username").trim().toLowerCase(Locale.ROOT),pass=param(r,"password");
            if(path.equals("/register")){
                String display=param(r,"display").trim();
                if(!user.matches("[a-z0-9_]{3,32}")||display.isEmpty()||display.length()>80||pass.length()<8||pass.length()>128){flash(r,"Choose a valid username and a password of at least 8 characters.");redirect(r,s,"register");return;}
                try{update(c,"INSERT INTO users(username,display_name,password_hash) VALUES(?,?,?)",user,display,newHash(pass));}catch(SQLIntegrityConstraintViolationException e){flash(r,"That username is already used.");redirect(r,s,"register");return;}
                flash(r,"Account created. Sign in to continue.");redirect(r,s,"login");return;
            }
            if(path.equals("/login")){
                if(pass.length()<=128)try(PreparedStatement q=c.prepareStatement("SELECT id,password_hash FROM users WHERE username=?")){q.setString(1,user);try(ResultSet rs=q.executeQuery()){if(rs.next()&&check(pass,rs.getString(2))){long id=rs.getLong(1);r.getSession().invalidate();r.getSession(true).setAttribute("uid",id);redirect(r,s,"feed");return;}}}
                flash(r,"Invalid username or password.");redirect(r,s,"login");return;
            }
            Long me=uid(r);if(me==null){redirect(r,s,"login");return;}
            String body=param(r,"body").trim();
            switch(path){
                case "/post": if(!body.isEmpty()&&body.length()<=1500)update(c,"INSERT INTO posts(user_id,body) VALUES(?,?)",me,body);else flash(r,"Posts must contain 1–1500 characters.");break;
                case "/comment": if(!body.isEmpty()&&body.length()<=500)update(c,"INSERT INTO comments(post_id,user_id,body) SELECT id,?,? FROM posts WHERE id=?",me,body,Long.parseLong(param(r,"id")));else flash(r,"Comments must contain 1–500 characters.");break;
                case "/delete":update(c,"DELETE FROM posts WHERE id=? AND user_id=?",Long.parseLong(param(r,"id")),me);break;
                case "/like":long id=Long.parseLong(param(r,"id"));if(update(c,"DELETE FROM likes WHERE post_id=? AND user_id=?",id,me)==0)update(c,"INSERT IGNORE INTO likes(post_id,user_id) SELECT id,? FROM posts WHERE id=?",me,id);break;
                default:s.sendError(404);return;
            }
            redirect(r,s,"feed");
        }catch(NumberFormatException e){s.sendError(400,"Invalid post ID");}catch(Exception e){getServletContext().log("Application error",e);s.sendError(503,"Unable to process request");}
    }
}
