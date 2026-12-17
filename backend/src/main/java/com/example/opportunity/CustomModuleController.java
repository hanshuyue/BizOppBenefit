package com.example.opportunity;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.io.IOException;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.function.Predicate;
import java.math.BigDecimal;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/modules")
class CustomModuleController {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    CustomModuleController(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    record Field(String label, String type, boolean required, List<String> options) {}
    private static final Set<String> CHOICE = Set.of("select","radio","multi");
    private static final Map<String,String> TYPES = Map.ofEntries(
        Map.entry("text","单行文字"), Map.entry("memo","多行文字"), Map.entry("person","人员"),
        Map.entry("number","数字"), Map.entry("date","日期"), Map.entry("select","下拉选择"),
        Map.entry("radio","单选"), Map.entry("multi","多选"), Map.entry("rating","星级评分"),
        Map.entry("phone","手机号"), Map.entry("email","邮箱"));
    record Definition(String name, List<Field> fields, Boolean enabled, int sortOrder, int revision, String menuGroup, String menuLabel, Permissions permissions) {}
    record Module(String id, String name, Field[] fields, boolean enabled, int sortOrder, int revision,
                  String creator, boolean mine, String createdAt, Long recordCount, String menuGroup, String menuLabel, boolean archived, Access access, Permissions permissions) {}
    record Answer(String value, String display) {}
    record Submission(String owner, String time, Answer[] answers, String id, int version, boolean editable) {}

    record Access(String scope, boolean submit, boolean editOwn, boolean exportRecords, boolean editAll) {
        boolean editable(long owner,long viewer) { return editAll || (editOwn && owner==viewer); }
        boolean canRead() { return !"none".equals(scope); }
        boolean visible() { return submit || canRead(); }
    }
    record Permissions(Access client, Access support, Access supervisor) {
        // Old definitions may contain a configurable supervisor rule. The fixed role always wins.
        Permissions { supervisor=SUPERVISOR_ACCESS; }
    }
    private static final Access SUPERVISOR_ACCESS=new Access("all",false,true,true,true);
    private static final Access DEFAULT_ACCESS=new Access("own",true,true,true,false);
    private static final Permissions DEFAULT_POLICY=new Permissions(DEFAULT_ACCESS,DEFAULT_ACCESS,SUPERVISOR_ACCESS);
    private static final Access ADMIN_ACCESS=new Access("all",true,true,true,true);
    private static final Access HIDDEN=new Access("none",false,false,false,false);

    private Permissions permissions(String value) {
        return value==null ? DEFAULT_POLICY : decode(value,Permissions.class);
    }

    private void validatePermissions(Permissions policy) {
        for (Access rule:Arrays.asList(policy.client(),policy.support())) {
            check(rule!=null && !rule.editAll() && rule.scope()!=null && Set.of("none","own","all").contains(rule.scope()));
            check(rule.canRead() || (!rule.editOwn() && !rule.exportRecords()));
        }
    }

    private String moduleRole(Authentication auth) {
        if (admin(auth)) return "ADMIN";
        return db.queryForObject("select case when module_role_confirmed=true then role when role='SUPERVISOR' then 'PENDING_SUPERVISOR' else 'UNCONFIRMED' end from app_user where username=?",
            String.class,auth.getName());
    }

    private Access access(String role,Permissions policy) {
        return switch(role) {
            case "ADMIN" -> ADMIN_ACCESS;
            case "CLIENT" -> policy.client();
            case "SUPPORT" -> policy.support();
            case "SUPERVISOR" -> SUPERVISOR_ACCESS;
            case "UNCONFIRMED","PENDING_SUPERVISOR" -> {
                // A self-selected registration role must not unlock role-specific privileges.
                var rules=List.of(policy.client(),policy.support());
                yield new Access(rules.stream().allMatch(Access::canRead)?"own":"none",
                    !"PENDING_SUPERVISOR".equals(role) && rules.stream().allMatch(Access::submit),rules.stream().allMatch(Access::editOwn),
                    rules.stream().allMatch(Access::exportRecords),false);
            }
            default -> HIDDEN;
        };
    }

    private void require(boolean allowed) {
        if (!allowed) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }

    private boolean admin(Authentication auth) {
        return auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
    }

    private long userId(Authentication auth) {
        return db.queryForObject("select id from app_user where username=?", Long.class, auth.getName());
    }

    private static void check(boolean valid) {
        if (!valid) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    private <T> T decode(String value, Class<T> type) {
        try {
            return json.readValue(value, type);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Invalid module data", ex);
        }
    }

    @GetMapping
    List<Module> modules(Authentication auth) {
        boolean manager = admin(auth);
        String role=moduleRole(auth);
        String count = manager ? "(select count(*) from custom_submission s where s.module_id=m.id)" : "null";
        return db.query("select m.*,u.username,u.display_name,"+count+" as entries from custom_module m "+
            "join app_user u on u.id=m.created_by "+(manager ? "" : "where m.enabled=true and m.archived_at is null ")+
            "order by m.sort_order,m.created_at,m.id",
            (rs,i) -> {
                var policy=permissions(rs.getString("permissions_json"));
                var rule=access(role,policy);
                return new Module(rs.getString("id"), rs.getString(rs.getTimestamp("archived_at")==null ? "name" : "archived_name"), decode(rs.getString("fields_json"), Field[].class),
                rs.getBoolean("enabled"),rs.getInt("sort_order"),rs.getInt("revision"),
                manager ? rs.getString("display_name") : null, manager && auth.getName().equals(rs.getString("username")),
                rs.getTimestamp("created_at").toString().substring(0,16),manager ? rs.getLong("entries") : null,
                rs.getString("menu_group"),rs.getString(rs.getTimestamp("archived_at")==null ? "menu_label" : "archived_label"),
                rs.getTimestamp("archived_at")!=null,rule,manager?policy:null);
            }).stream().filter(m->m.access().visible()).toList();
    }

    @PostMapping
    @Transactional
    Map<String,String> publish(Authentication auth, @RequestBody Definition input) throws JsonProcessingException {
        return save(auth, null, input);
    }

    @PutMapping("/{id}")
    @Transactional
    Map<String,String> update(Authentication auth, @PathVariable UUID id, @RequestBody Definition input) throws JsonProcessingException {
        return save(auth, id, input);
    }

    private Field[] lockModule(Authentication auth, UUID id, int revision, boolean archived) {
        if (!admin(auth)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var rows = db.queryForList("select fields_json,revision,archived_at from custom_module where id=? for update",id.toString());
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var row = rows.get(0);
        if ((row.get("archived_at")!=null)!=archived) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (((Number)row.get("revision")).intValue()!=revision) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return decode((String)row.get("fields_json"),Field[].class);
    }

    private boolean hasRecords(UUID id) {
        return !db.queryForList("select id from custom_submission where module_id=? limit 1 for update",id.toString()).isEmpty();
    }

    @DeleteMapping("/{id}")
    @Transactional
    void remove(Authentication auth, @PathVariable UUID id, @RequestParam int revision) {
        lockModule(auth,id,revision,false);
        // Keep the original row and its submissions, freeing both unique menu keys.
        db.update("update custom_module set archived_name=name,archived_label=menu_label,archived_at=current_timestamp,"+
            "name=?,menu_label=null,enabled=false,revision=revision+1 where id=?",UUID.randomUUID().toString(),id.toString());
        TransactionalAudit.record(db,auth,"/api/modules");
    }

    @PostMapping("/{id}/restore")
    @Transactional
    void restore(Authentication auth, @PathVariable UUID id, @RequestParam int revision) {
        lockModule(auth,id,revision,true);
        String title=db.queryForObject("select menu_group from custom_module where id=?",String.class,id.toString());
        registerGroup(userId(auth),title,false);
        try {
            db.update("update custom_module set name=archived_name,menu_label=archived_label,archived_at=null,"+
                "archived_name=null,archived_label=null,enabled=false,revision=revision+1 where id=?",id.toString());
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        TransactionalAudit.record(db,auth,"/api/modules");
    }

    private static final Set<String> BUILTIN = Set.of("商机管理","解决方案库","项目工具");
    private static final Set<String> RESERVED = Set.of("系统管理","账号管理","智能模块管理","目录汇总","个人设置");
    record GroupTitle(String title) {}
    record RenameGroup(String current, String replacement) {}

    private long groupOwner(Authentication auth) {
        if (!admin(auth)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return userId(auth);
    }

    private String customTitle(String raw) {
        check(raw!=null);
        String title=raw.strip();
        check(!title.isBlank() && title.length()<=40 && !BUILTIN.contains(title) && !RESERVED.contains(title));
        return title;
    }

    @GetMapping("/groups")
    List<String> groups(Authentication auth) {
        require(admin(auth));
        return db.queryForList("select distinct title from custom_module_group order by title",String.class);
    }

    private void registerGroup(long owner,String title,boolean explicit) {
        if (BUILTIN.contains(title)) return;
        boolean exists=!db.queryForList("select title from custom_module_group where title=? for update",
            String.class,title).isEmpty();
        if (!explicit && exists) return;
        if (exists)
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        try {
            db.update("insert into custom_module_group(created_by,title) values(?,?)",owner,title);
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
    }

    @PostMapping("/groups")
    @Transactional
    void createGroup(Authentication auth,@RequestBody GroupTitle request) {
        registerGroup(groupOwner(auth),customTitle(request.title()),true);
        TransactionalAudit.record(db,auth,"/api/modules");
    }

    @DeleteMapping("/groups")
    @Transactional
    void deleteGroup(Authentication auth,@RequestParam String title) {
        require(admin(auth));
        title=customTitle(title);
        if (db.update("delete from custom_module_group where title=?",title)==0)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (db.queryForObject("select count(*) from custom_module where menu_group=? and archived_at is null",Long.class,title)>0)
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        TransactionalAudit.record(db,auth,"/api/modules");
    }

    @PutMapping("/groups/rename")
    @Transactional
    void renameGroup(Authentication auth, @RequestBody RenameGroup request) {
        long owner=groupOwner(auth);
        String current=customTitle(request.current()), replacement=customTitle(request.replacement());
        check(!current.equals(replacement));
        registerGroup(owner,replacement,true);
        if (db.update("delete from custom_module_group where title=?",current)==0)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        db.update("update custom_module set menu_group=?,revision=revision+1 where menu_group=?",
            replacement,current);
        TransactionalAudit.record(db,auth,"/api/modules");
    }

    private List<String> options(Field f) {
        if (!CHOICE.contains(f.type())) return List.of();
        check(f.options()!=null && !f.options().isEmpty() && f.options().size()<=30);
        var choices=new LinkedHashSet<String>();
        for (String raw:f.options()) {
            check(raw!=null && !raw.isBlank() && raw.strip().length()<=40 && !raw.contains("、")
                && !raw.contains("\n") && !raw.contains("\r") && choices.add(raw.strip()));
        }
        return List.copyOf(choices);
    }

    private Map<String,String> save(Authentication auth, UUID id, Definition input) throws JsonProcessingException {
        if (!admin(auth)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        check(input.sortOrder()>=0 && input.sortOrder()<=9999);
        check(input.name()!=null && !input.name().isBlank() && input.name().length()<=40);
        String group = input.menuGroup()==null ? "自定义模块" : input.menuGroup().strip();
        String label = input.menuLabel()==null ? input.name().strip() : input.menuLabel().strip();
        check(!group.isBlank() && group.length()<=40 && !label.isBlank() && label.length()<=40);
        check(!RESERVED.contains(group));
        check(!Set.of("商机管理/项目驾驶舱","商机管理/新建商机","商机管理/商机导入","商机管理/商机目录",
            "解决方案库/方案库","解决方案库/生态库","项目工具/ICT项目收益测算","项目工具/项目基本情况").contains(group+"/"+label));
        check(input.fields()!=null && !input.fields().isEmpty() && input.fields().size()<=30);
        var labels = new HashSet<String>();
        var fields = new ArrayList<Field>();
        for (var f : input.fields()) {
            check(f!=null && f.label()!=null && !f.label().isBlank() && f.label().length()<=40);
            check(labels.add(f.label().strip()) && f.type()!=null &&
                TYPES.containsKey(f.type()));
            fields.add(new Field(f.label().strip(), f.type(), f.required(), options(f)));
        }
        String definition=json.writeValueAsString(fields);
        check(definition.getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=65535);
        registerGroup(userId(auth),group,false);
        String key = (id==null ? UUID.randomUUID() : id).toString();
        boolean enabled = !Boolean.FALSE.equals(input.enabled());
        try {
            if (id==null) {
                db.update("insert into custom_module(id,name,fields_json,created_by,enabled,sort_order,menu_group,menu_label) values(?,?,?,?,?,?,?,?)",
                    key,input.name().strip(),definition,userId(auth),enabled,input.sortOrder(),group,label);
            } else {
                Field[] old = lockModule(auth,id,input.revision(),false);
                // Answers use field positions. Existing columns must retain their meaning.
                if (hasRecords(id)) {
                    check(fields.size()>=old.length);
                    for (int i=0;i<old.length;i++) {
                        check(old[i].label().equals(fields.get(i).label()) && old[i].type().equals(fields.get(i).type()));
                        if (CHOICE.contains(old[i].type())) check(fields.get(i).options().containsAll(old[i].options()));
                    }
                }
                db.update("update custom_module set name=?,fields_json=?,enabled=?,sort_order=?,menu_group=?,menu_label=?,revision=revision+1 where id=?",
                    input.name().strip(),definition,enabled,input.sortOrder(),group,label,key);
            }
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        // Older clients and enable/move actions omit permissions. Keep the saved policy.
        if (input.permissions()!=null) {
            validatePermissions(input.permissions());
            db.update("update custom_module set permissions_json=? where id=?",json.writeValueAsString(input.permissions()),key);
        }
        TransactionalAudit.record(db,auth,"/api/modules");
        return Map.of("id",key);
    }

    @GetMapping("/{id}/people")
    List<Map<String,Object>> people(Authentication auth,@PathVariable UUID id) {
        var config=config(auth,id,false,null);
        require((config.access().submit() || config.access().editOwn())
            && Arrays.stream(config.fields()).anyMatch(f->"person".equals(f.type())));
        return db.queryForList("select id,display_name from app_user where enabled=true and deleted=false order by display_name,id");
    }

    private record Config(Field[] fields,Access access,int revision) {}
    private Config config(Authentication auth,UUID id, boolean write,Integer revision) {
        String role=moduleRole(auth);
        var rows=db.query("select fields_json,permissions_json,revision from custom_module where id=? and enabled=true and archived_at is null"+(write?" for update":""),
            (rs,i)->new Config(decode(rs.getString(1),Field[].class),access(role,permissions(rs.getString(2))),rs.getInt(3)),id.toString());
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var config=rows.get(0);
        require(config.access().visible());
        if (write && (revision==null?1:revision)!=config.revision()) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return config;
    }

    private Answer validate(Field field, String raw) {
        String value = raw==null ? "" : raw.strip();
        if (value.isEmpty()) {
            check(!field.required());
            return new Answer("", "");
        }
        check(value.length() <= (Set.of("memo","multi").contains(field.type()) ? 2000 : 200));
        String display = value;
        switch (field.type()) {
            case "date" -> {
                check(value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"));
                try { LocalDate.parse(value); }
                catch (DateTimeParseException ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
            }
            case "number" -> check(value.matches("-?[0-9]{1,16}([.][0-9]{1,8})?"));
            case "select", "radio" -> check(field.options().contains(value));
            case "multi" -> {
                var selected=Arrays.asList(value.split("、",-1));
                check(new HashSet<>(selected).size()==selected.size() && field.options().containsAll(selected));
            }
            case "rating" -> check(value.matches("[1-5]"));
            case "phone" -> check(value.matches("1[3-9][0-9]{9}"));
            case "email" -> check(value.matches("[^\\s@]+@[^\\s@]+[.][^\\s@]+"));
            case "person" -> {
                check(value.matches("[1-9][0-9]{0,17}"));
                var names = db.queryForList("select display_name from app_user where id=? and enabled=true and deleted=false",
                    String.class, Long.parseLong(value));
                check(!names.isEmpty());
                display = names.get(0) + " (#" + value + ")";
            }
        }
        return new Answer(value, display);
    }

    @PostMapping("/{id}/records")
    @Transactional
    void submit(Authentication auth, @PathVariable UUID id, @RequestParam(required=false) Integer revision, @RequestBody List<String> values) throws JsonProcessingException {
        var config=config(auth,id,true,revision);
        require(config.access().submit());
        var schema=config.fields();
        var answers = validateAnswers(schema,values);
        db.update("insert into custom_submission(id,module_id,owner_id,answers_json) values(?,?,?,?)",
            UUID.randomUUID().toString(), id.toString(), userId(auth), json.writeValueAsString(answers));
        TransactionalAudit.record(db,auth,"/api/modules");
    }

    private List<Answer> validateAnswers(Field[] schema, List<String> values) {
        check(values.size()==schema.length);
        var answers = new ArrayList<Answer>();
        for (int i=0; i<schema.length; i++) answers.add(validate(schema[i], values.get(i)));
        check(answers.stream().anyMatch(a -> !a.value().isEmpty()));
        return answers;
    }

    @PutMapping("/{id}/records/{recordId}")
    @Transactional
    void editRecord(Authentication auth, @PathVariable UUID id, @PathVariable UUID recordId,
                    @RequestParam int revision, @RequestParam int version,
                    @RequestBody List<String> values) throws JsonProcessingException {
        var config=config(auth,id,true,revision);
        var rule=config.access();
        require(rule.editOwn() || rule.editAll());
        long viewer=userId(auth);
        var versions=db.query("select row_version,owner_id from custom_submission where module_id=? and id=? for update",
            (rs,i)->rule.editable(rs.getLong(2),viewer)?rs.getInt(1):null,id.toString(),recordId.toString());
        if (versions.isEmpty() || versions.get(0)==null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (versions.get(0)!=version) throw new ResponseStatusException(HttpStatus.CONFLICT);
        var answers=validateAnswers(config.fields(),values);
        db.update("update custom_submission set answers_json=?,row_version=row_version+1 where module_id=? and id=?",
            json.writeValueAsString(answers),id.toString(),recordId.toString());
        TransactionalAudit.record(db,auth,"/api/modules");
    }

    @GetMapping("/{id}/records")
    Map<String,Object> records(Authentication auth, @PathVariable UUID id, @RequestParam(defaultValue="1") int page) {
        check(page>0);
        var rule=config(auth,id,false,null).access();
        var scope = scope(auth,id,null,rule);
        var params = scope.params();
        var total = db.queryForObject("select count(*)"+scope.filter(), Long.class, params.toArray());
        params.add((page-1)*20L);
        long viewer = userId(auth);
        var rows = db.query(scope.ordered()+" limit 20 offset ?",
            (rs,i) -> new Submission(rs.getString(1),rs.getTimestamp(2).toLocalDateTime().toString().replace('T',' '),
                decode(rs.getString(3), Answer[].class),rs.getString(4),rs.getInt(5),rule.editable(rs.getLong(6),viewer)), params.toArray());
        return Map.of("total",total,"rows",rows);
    }

    record Criterion(int index, String text, String lower, String upper) {}
    record PeriodFilter(int index, String unit, int year, int part) {}
    record Search(String keyword, List<Criterion> filters, PeriodFilter period, UUID recordId) {}

    private Predicate<Answer[]> periodRule(Field[] schema, PeriodFilter period) {
        int i=period.index();
        check(i>=0 && i<schema.length && "date".equals(schema[i].type()));
        check(period.year()>=1 && period.year()<=9999 && period.unit()!=null);
        int months=switch(period.unit()) {
            case "month" -> 1;
            case "quarter" -> 3;
            case "year" -> 12;
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        };
        check(period.part()>=1 && period.part()<=12/months);
        LocalDate start=LocalDate.of(period.year(),1+(period.part()-1)*months,1);
        String lower=start.toString(), upper=start.plusMonths(months).minusDays(1).toString();
        return answers -> i<answers.length && answers[i].value().compareTo(lower)>=0
            && answers[i].value().compareTo(upper)<=0;
    }

    private String term(String input) {
        if (input==null) return "";
        check(input.length()<=200);
        return input.strip().toLowerCase(Locale.ROOT);
    }

    private int compare(String type, String left, String right) {
        return "number".equals(type) ? new BigDecimal(left).compareTo(new BigDecimal(right)) : left.compareTo(right);
    }

    private Predicate<Answer[]> matcher(Field[] schema, Search query) {
        if (query==null) return answers -> true;
        String keyword = term(query.keyword());
        var rules = new ArrayList<Predicate<Answer[]>>();
        if (query.period()!=null) rules.add(periodRule(schema,query.period()));
        if (!keyword.isEmpty()) rules.add(answers -> Arrays.stream(answers)
            .anyMatch(a -> a.display().toLowerCase(Locale.ROOT).contains(keyword)));
        if (query.filters()!=null) {
            check(query.filters().size()<=schema.length);
            for (Criterion c : query.filters()) {
                check(c!=null && c.index()>=0 && c.index()<schema.length);
                Field field = schema[c.index()];
                String text = term(c.text()), lower = term(c.lower()), upper = term(c.upper());
                if (text.isEmpty() && lower.isEmpty() && upper.isEmpty()) continue;
                if (!lower.isEmpty() || !upper.isEmpty()) {
                    check(Set.of("number","date").contains(field.type()));
                    if (!lower.isEmpty()) validate(field,lower);
                    if (!upper.isEmpty()) validate(field,upper);
                    check(lower.isEmpty() || upper.isEmpty() || compare(field.type(),lower,upper)<=0);
                }
                rules.add(answers -> {
                    if (c.index()>=answers.length) return false;
                    Answer answer = answers[c.index()];
                    String value = answer.value();
                    boolean matched=CHOICE.contains(field.type()) && !text.isEmpty()
                        ? Arrays.asList(value.split("、")).contains(c.text().strip())
                        : answer.display().toLowerCase(Locale.ROOT).contains(text);
                    return !value.isEmpty() && matched
                        && (lower.isEmpty() || compare(field.type(),value,lower)>=0)
                        && (upper.isEmpty() || compare(field.type(),value,upper)<=0);
                });
            }
        }
        return answers -> rules.stream().allMatch(rule -> rule.test(answers));
    }

    @PostMapping("/{id}/records/search")
    @Transactional(readOnly=true)
    Map<String,Object> search(Authentication auth, @PathVariable UUID id, @RequestParam(defaultValue="1") int page,
                              @RequestBody Search query) {
        check(page>0);
        var config=config(auth,id,false,null);
        var rule=config.access();
        var scope=scope(auth,id,query,rule);
        var matches=matcher(config.fields(),query);
        long viewer = userId(auth), offset = (page-1)*20L;
        long[] total = {0};
        var rows = new ArrayList<Submission>();
        db.query(scope.ordered(),(org.springframework.jdbc.core.RowCallbackHandler) rs -> {
            var answers = decode(rs.getString(3),Answer[].class);
            if (!matches.test(answers) || total[0]++<offset || rows.size()>=20) return;
            rows.add(new Submission(rs.getString(1),rs.getTimestamp(2).toLocalDateTime().toString().replace('T',' '),
                answers,rs.getString(4),rs.getInt(5),rule.editable(rs.getLong(6),viewer)));
        },scope.params().toArray());
        return Map.of("total",total[0],"rows",rows);
    }

    private record Scope(String filter, List<Object> params) {
        String ordered() {
            return "select u.display_name,s.created_at,s.answers_json,s.id,s.row_version,s.owner_id"+filter+" order by s.created_at desc,s.id desc";
        }
    }

    private Scope scope(Authentication auth, UUID id, Search query,Access rule) {
        require(rule.canRead());
        String filter = " from custom_submission s join app_user u on u.id=s.owner_id where s.module_id=?";
        var params = new ArrayList<Object>();
        params.add(id.toString());
        if (!"all".equals(rule.scope())) {
            filter += " and s.owner_id=?";
            params.add(userId(auth));
        }
        if (query!=null && query.recordId()!=null) {
            filter += " and s.id=?";
            params.add(query.recordId().toString());
        }
        return new Scope(filter,params);
    }

    @RequestMapping(value="/{id}/export.xlsx", method={RequestMethod.GET,RequestMethod.POST}, produces="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    @Transactional(readOnly=true)
    void export(Authentication auth, @PathVariable UUID id, @RequestParam(defaultValue="false") boolean fieldsOnly,
                @RequestBody(required=false) Search query, HttpServletResponse response) throws IOException {
        Field[] schema;
        Access rule;
        if (fieldsOnly) {
            if (!admin(auth)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            var rows = db.queryForList("select fields_json from custom_module where id=? and archived_at is null",String.class,id.toString());
            if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            rule=ADMIN_ACCESS;
            schema = decode(rows.get(0),Field[].class);
        } else {
            var config=config(auth,id,false,null);
            rule=config.access();
            require(rule.canRead() && rule.exportRecords());
            schema=config.fields();
        }
        try (var book = new SXSSFWorkbook(100)) {
            var header = book.createCellStyle();
            var font = book.createFont();
            font.setBold(true);
            font.setColor(IndexedColors.WHITE.getIndex());
            header.setFont(font);
            header.setFillForegroundColor(IndexedColors.ROYAL_BLUE.getIndex());
            header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            if (!fieldsOnly) {
                var scope = scope(auth,id,query,rule);
                var matches = matcher(schema,query);
                var sheet = book.createSheet("填报记录");
                var titles = new ArrayList<String>();
                for (Field field : schema) titles.add(field.label());
                titles.add("填报人");
                titles.add("提交时间");
                heading(sheet,header,titles);
                var date = book.createCellStyle();
                date.setDataFormat(book.createDataFormat().getFormat("yyyy-mm-dd"));
                var time = book.createCellStyle();
                time.setDataFormat(book.createDataFormat().getFormat("yyyy-mm-dd hh:mm:ss"));
                int[] index = {1};
                db.query(scope.ordered(), (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                    var answers = decode(rs.getString(3),Answer[].class);
                    if (!matches.test(answers)) return;
                    Row row = sheet.createRow(index[0]++);
                    for (int i=0;i<Math.min(schema.length,answers.length);i++) {
                        String value = answers[i].display();
                        if (value.isEmpty()) continue;
                        Cell cell = row.createCell(i);
                        if ("date".equals(schema[i].type()) && LocalDate.parse(value).getYear()>=1901) {
                            cell.setCellValue(LocalDate.parse(value));
                            cell.setCellStyle(date);
                        } else if ("number".equals(schema[i].type()) && new java.math.BigDecimal(value).precision()<=15) {
                            cell.setCellValue(Double.parseDouble(value));
                        } else {
                            cell.setCellValue(value);
                        }
                    }
                    row.createCell(schema.length).setCellValue(rs.getString(1));
                    var submitted = row.createCell(schema.length+1);
                    submitted.setCellValue(rs.getTimestamp(2).toLocalDateTime());
                    submitted.setCellStyle(time);
                },scope.params().toArray());
                if (query!=null && query.recordId()!=null && index[0]==1)
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND);
                sheet.setAutoFilter(new CellRangeAddress(0,index[0]-1,0,titles.size()-1));
            }
            var config = book.createSheet("字段配置");
            heading(config,header,List.of("序号","字段名称","控件类型","是否必填","可选项"));
            config.setColumnWidth(1,40*256);
            config.setColumnWidth(4,50*256);
            for (int i=0;i<schema.length;i++) {
                Row row = config.createRow(i+1);
                row.createCell(0).setCellValue(i+1);
                row.createCell(1).setCellValue(schema[i].label());
                row.createCell(2).setCellValue(TYPES.get(schema[i].type()));
                row.createCell(3).setCellValue(schema[i].required()?"是":"否");
                if (CHOICE.contains(schema[i].type())) row.createCell(4).setCellValue(String.join("、",schema[i].options()));
            }
            response.setHeader("Content-Disposition","attachment; filename=module.xlsx");
            response.setHeader("Cache-Control","no-store");
            response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            book.write(response.getOutputStream());
        }
    }

    private void heading(Sheet sheet, CellStyle style, List<String> names) {
        sheet.createFreezePane(0,1);
        Row row = sheet.createRow(0);
        row.setHeightInPoints(24);
        for (int i=0;i<names.size();i++) {
            var cell = row.createCell(i);
            cell.setCellValue(names.get(i));
            cell.setCellStyle(style);
            sheet.setColumnWidth(i,Math.min(64,Math.max(24,names.get(i).length()*2+4))*256);
        }
    }
}
