package com.example.opportunity;

import java.math.BigDecimal;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/opportunities")
class OpportunityController {
    private final JdbcTemplate db; private final ModelService modelService;
    OpportunityController(JdbcTemplate db,ModelService modelService) { this.db = db; this.modelService=modelService; }
    private void auditWrite(Authentication auth) {
        TransactionalAudit.record(db,auth,"/api/opportunities");
    }
    record Form(@NotBlank @Size(max=80) String code, @NotBlank @Size(max=200) String name,
                @NotBlank @Size(max=40) String industry, @Size(max=100) String district,
                @Size(max=200) String groupName, @DecimalMin("0") @Digits(integer=16, fraction=2) BigDecimal amount,
                Integer version, @Size(max=80) String category, @Size(max=40) String purchaseMethod,
                java.time.LocalDate tenderDate, @Size(max=40) String fundingSource, @Size(max=1000) String competitor,
                @Size(max=100) String budgetScore, @Size(max=100) String relationshipScore, @Size(max=100) String urgencyScore) {}
    private boolean role(Authentication auth,String role) { return auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_"+role)); }
    private boolean supervisor(Authentication auth) { return role(auth,"SUPERVISOR") || role(auth,"ADMIN"); }
    private void checkIndustry(Authentication auth,String industry) {
        if (role(auth,"ADMIN")) return;
        Integer count=db.queryForObject("select count(*) from user_industry ui join app_user u on u.id=ui.user_id where u.username=? and ui.industry=?",Integer.class,auth.getName(),industry);
        if(count==null || count==0) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"无此行业权限");
    }
    private Map<String,Object> find(long id, Authentication auth) {
        var rows = db.queryForList("select o.*, u.display_name as owner_display_name from opportunity o left join app_user u on u.username=o.owner where o.id=? and o.deleted=false", id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var row = rows.get(0);
        if (!supervisor(auth)) {
            try { checkIndustry(auth,(String)row.get("industry")); } catch(ResponseStatusException ex) { throw new ResponseStatusException(HttpStatus.NOT_FOUND); }
        }
        return row;
    }
    private static final String OPPORTUNITY_LIST_SELECT = """
            select o.*, owner_account.display_name as owner_display_name,
                   (select f.content from opportunity_follow_up f
                    where f.opportunity_id=o.id order by f.id desc limit 1) as latest_follow_up
            from opportunity o
            left join app_user owner_account on owner_account.username=o.owner
            """;

    @GetMapping List<Map<String,Object>> list(Authentication auth) {
        if (supervisor(auth)) return db.queryForList(OPPORTUNITY_LIST_SELECT + "where o.deleted=false order by o.id desc");

        return db.queryForList(OPPORTUNITY_LIST_SELECT + "join user_industry ui on ui.industry=o.industry join app_user u on u.id=ui.user_id where u.username=? and o.deleted=false order by o.id desc",auth.getName());
    }
    // 数据指纹按当前账号的可见范围计算，既覆盖跨进程写入，也不会泄露其他行业的变化。
    private static final java.util.concurrent.Semaphore CHANGE_WAITS = new java.util.concurrent.Semaphore(80);
    private String changeCursor(Authentication auth) throws Exception {
        String query = """
                select o.id, o.version,
                       (select max(f.id) from opportunity_follow_up f where f.opportunity_id=o.id) as follow_up_id
                from opportunity o
                """;
        var revisions = supervisor(auth)
                ? db.queryForList(query + "where o.deleted=false order by o.id")
                : db.queryForList(query + """
                        join user_industry ui on ui.industry=o.industry
                        join app_user u on u.id=ui.user_id
                        where u.username=? and o.deleted=false order by o.id
                        """, auth.getName());
        var bytes = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsBytes(revisions);
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
    }
    @GetMapping("/changes")
    org.springframework.web.context.request.async.WebAsyncTask<Map<String,Object>> changes(Authentication auth, @RequestParam(defaultValue="") String cursor) {
        if (!cursor.isEmpty() && !cursor.matches("[0-9a-f]{64}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"无效的数据版本");
        return new org.springframework.web.context.request.async.WebAsyncTask<>(30000L, () -> {
            if (!CHANGE_WAITS.tryAcquire()) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"同步繁忙，请稍后重试");
            try {
                long end = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(24);
                String current;
                do {
                    current = changeCursor(auth);
                    if (!current.equals(cursor)) return Map.of("cursor",current,"changed",true);
                    if (System.nanoTime() >= end) return Map.of("cursor",current,"changed",false);
                    Thread.sleep(2000);
                } while (!Thread.currentThread().isInterrupted());
                throw new InterruptedException();
            } finally { CHANGE_WAITS.release(); }
        });
    }
    private void requireWrite(Map<String,Object> row, Authentication auth) {
        checkIndustry(auth, (String) row.get("industry"));
    }
    @GetMapping(value="/export.xlsx", produces="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    org.springframework.http.ResponseEntity<byte[]> exportExcel(Authentication auth) throws java.io.IOException {
        if(!supervisor(auth)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return excel(db.queryForList("select o.*, u.display_name as owner_display_name from opportunity o left join app_user u on u.username=o.owner where o.deleted=false order by o.id desc"));
    }
    @GetMapping(value="/special-bonds/export.xlsx", produces="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    org.springframework.http.ResponseEntity<byte[]> exportSpecialBonds(Authentication auth) throws java.io.IOException {
        var items = supervisor(auth)
            ? db.queryForList("select o.*, u.display_name as owner_display_name from opportunity o left join app_user u on u.username=o.owner where o.deleted=false and o.funding_source=? order by o.id desc", "专项债")
            : db.queryForList("select o.*, owner_account.display_name as owner_display_name from opportunity o left join app_user owner_account on owner_account.username=o.owner join user_industry ui on ui.industry=o.industry join app_user u on u.id=ui.user_id where u.username=? and o.deleted=false and o.funding_source=? order by o.id desc", auth.getName(), "专项债");
        return excel(items);
    }
    @GetMapping(value="/{id}/export.xlsx", produces="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    org.springframework.http.ResponseEntity<byte[]> exportOne(@PathVariable long id, Authentication auth) throws java.io.IOException {
        return excel(java.util.List.of(find(id,auth)));
    }
    private org.springframework.http.ResponseEntity<byte[]> excel(List<Map<String,Object>> items) throws java.io.IOException {
        try(var book=new org.apache.poi.xssf.usermodel.XSSFWorkbook(); var out=new java.io.ByteArrayOutputStream()) {
            var header=book.createCellStyle(); var font=book.createFont(); font.setBold(true); font.setColor(org.apache.poi.ss.usermodel.IndexedColors.WHITE.getIndex()); header.setFont(font); header.setFillForegroundColor(org.apache.poi.ss.usermodel.IndexedColors.DARK_BLUE.getIndex()); header.setFillPattern(org.apache.poi.ss.usermodel.FillPatternType.SOLID_FOREGROUND);
            var base=book.createSheet("商机信息"); var follows=book.createSheet("跟进记录"); var changes=book.createSheet("修改记录");
            String[] keys={"code","name","industry","district","group_name","amount","business_status","category","purchase_method","tender_date","funding_source","competitor","budget_score","relationship_score","urgency_score","owner_display_name","partner","overview","blockers","progress_status","generic_project_code","closure_status","closure_date","closure_summary","created_at"};
            String[] labels={"商机编号","商机名称","行业","区县","集团名称","商机金额（万元）","商机状态","项目分类","采购方式","招标时间","资金来源","竞对情况","客户预算评分","客情评分","客户迫切程度评分","负责人","合作伙伴","项目概述","卡点与等待事项","攻坚项目状态","泛项目编码","闭环项目状态","闭环时间","项目成败总结","创建时间"};
            sheetHeader(base,labels,header); sheetHeader(follows,new String[]{"商机编号","跟进内容","下一步计划","记录人","时间"},header); sheetHeader(changes,new String[]{"商机编号","操作人","修改记录","时间"},header);
            int r=1, f=1, c=1;
            for(var item:items) {
                var row=base.createRow(r++); for(int i=0;i<keys.length;i++) cell(row,i,"amount".equals(keys[i]) && item.get(keys[i]) != null ? ((BigDecimal)item.get(keys[i])).movePointLeft(4).stripTrailingZeros().toPlainString() : item.get(keys[i]));
                var id=item.get("id"); var code=item.get("code");
                for(var entry:db.queryForList("select f.*, u.display_name as actor_display_name from opportunity_follow_up f left join app_user u on u.username=f.actor where f.opportunity_id=? order by f.id",id)){var x=follows.createRow(f++);cell(x,0,code);cell(x,1,entry.get("content"));cell(x,2,entry.get("next_plan"));cell(x,3,entry.get("actor_display_name"));cell(x,4,entry.get("created_at"));}
                for(var entry:db.queryForList("select c.*, u.display_name as actor_display_name from opportunity_change c left join app_user u on u.username=c.actor where c.opportunity_id=? order by c.id",id)){var x=changes.createRow(c++);cell(x,0,code);cell(x,1,entry.get("actor_display_name"));cell(x,2,entry.get("details"));cell(x,3,entry.get("created_at"));}
            }
            book.write(out); return org.springframework.http.ResponseEntity.ok().header("Content-Disposition","attachment; filename=opportunities.xlsx").contentType(org.springframework.http.MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).body(out.toByteArray());
        }
    }
    private void sheetHeader(org.apache.poi.ss.usermodel.Sheet sheet,String[] labels,org.apache.poi.ss.usermodel.CellStyle style) {
        var row=sheet.createRow(0); for(int i=0;i<labels.length;i++){var cell=row.createCell(i);cell.setCellValue(labels[i]);cell.setCellStyle(style);sheet.setColumnWidth(i, 22*256);} sheet.createFreezePane(0,1); sheet.setAutoFilter(new org.apache.poi.ss.util.CellRangeAddress(0,0,0,labels.length-1));
    }
    private void cell(org.apache.poi.ss.usermodel.Row row,int index,Object value) { var cell=row.createCell(index); if(value instanceof Number n) cell.setCellValue(n.doubleValue()); else cell.setCellValue(java.util.Objects.toString(value,"")); }
    record Partner(String name,String industry,String scene) {}
    List<Partner> catalog() {
        return db.query("select partner_name,industry,scene from ecosystem_partner where partner_name is not null and industry is not null and scene is not null order by id",(rs,n)->new Partner(rs.getString(1),rs.getString(2),rs.getString(3)));
    }
    List<String> scenesFor(String industry) throws java.io.IOException { return catalog().stream().filter(p->p.industry().equals(industry)).map(Partner::scene).distinct().sorted().toList(); }
    @GetMapping("/{id}/scenes") Map<String,Object> scenes(@PathVariable long id,Authentication auth) throws java.io.IOException {
        var item=find(id,auth);String industry=java.util.Objects.toString(item.get("industry"),""); return java.util.Map.of("industry",industry,"scenes",scenesFor(industry));
    }
    record SceneRequest(@NotBlank @Size(max=300) String scene) {}
    @PostMapping("/{id}/partners") Map<String,Object> partners(@PathVariable long id,@Valid @RequestBody SceneRequest input,Authentication auth) throws java.io.IOException {
        var item=find(id,auth);String industry=java.util.Objects.toString(item.get("industry"),"");
        if(!scenesFor(industry).contains(input.scene())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"场景不属于当前行业");
        var seen=new java.util.LinkedHashMap<String,Map<String,String>>();
        for(var p:catalog()) if(p.industry().equals(industry) && p.scene().equals(input.scene())) { seen.putIfAbsent(p.name(),java.util.Map.of("name",p.name(),"industry",p.industry(),"scene",p.scene())); if(seen.size()==3) break; }
        return java.util.Map.of("partners",seen.values(),"industry",industry,"scene",input.scene(),"source","生态库（初始来源：山东移动DICT合作伙伴库清单二级库）");
    }
    @PostMapping("/{id}/summary") Map<String,Object> summary(@PathVariable long id,Authentication auth) {
        var item=find(id,auth); String overview=java.util.Objects.toString(item.get("overview"),"").trim(), industry=java.util.Objects.toString(item.get("industry"),"");
        if(overview.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请先填写并保存项目概述");
        var mapper=new com.fasterxml.jackson.databind.ObjectMapper();
        try {
            var scenes=scenesFor(industry);
            String prompt="只依据项目概述，用一两句话概括项目背景和主要内容，不要列清单，不要加入其他字段或编造。然后根据概述从给定场景中选择最相关的一项；若没有足够依据则场景为空字符串。仅输出 JSON 对象，字段 summary 和 scene 均为字符串。项目概述：\n"+overview+"\n行业："+industry+"\n可选场景："+mapper.writeValueAsString(scenes);
            String content=modelService.chat(prompt,true); var generated=mapper.readTree(content);
            String summary=generated.path("summary").asText("").trim(), scene=generated.path("scene").asText("").trim();
            if(summary.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"模型未返回概况");
            return java.util.Map.of("summary",summary,"inferredScene",scenes.contains(scene)?scene:"","industry",industry,"scenes",scenes);
        } catch(ResponseStatusException e) { throw e; } catch(Exception e) { throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"模型或合作伙伴库暂不可用，请检查配置和网络"); }
    }
    @GetMapping("/{id}") Map<String,Object> detail(@PathVariable long id, Authentication auth) { return find(id, auth); }
    record StatusUpdate(@NotBlank @Pattern(regexp="跟进|暂停|签约|终止") String status, @Pattern(regexp="需求沟通|方案递送|达成合作意向") String progressStatus, @NotNull Integer version) {}
    @PutMapping("/{id}/status") @Transactional Map<String,Object> status(@PathVariable long id,@Valid @RequestBody StatusUpdate input,Authentication auth) {
        var old=find(id,auth); requireWrite(old,auth);
        if(input.progressStatus()!=null && !"跟进".equals(input.status())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"只有跟进状态可设置推进阶段");
        String nextProgress=input.progressStatus()!=null ? input.progressStatus() : (String)old.get("progress_status");
        if(db.update("update opportunity set business_status=?,progress_status=?,version=version+1 where id=? and version=? and deleted=false",input.status(),nextProgress,id,input.version())==0) throw new ResponseStatusException(HttpStatus.CONFLICT,"数据已被修改，请刷新");
        logField(id,auth.getName(),"商机状态",old.get("business_status"),input.status());
        logField(id,auth.getName(),"推进状态",old.get("progress_status"),nextProgress);
        auditWrite(auth);
        return find(id,auth);
    }
    @DeleteMapping("/{id}") @Transactional void delete(@PathVariable long id,@RequestParam int version,Authentication auth) {
        var old=find(id,auth); requireWrite(old,auth);
        if(db.update("update opportunity set deleted=true,version=version+1 where id=? and version=? and deleted=false",id,version)==0) throw new ResponseStatusException(HttpStatus.CONFLICT,"数据已被修改，请刷新");
        db.update("insert into opportunity_change(opportunity_id,actor,details) values(?,?,?)",id,auth.getName(),"删除商机（逻辑删除）");
        auditWrite(auth);
    }
    @GetMapping("/{id}/history") List<Map<String,Object>> history(@PathVariable long id, Authentication auth) {
        find(id, auth); return db.queryForList("select c.actor, c.details, c.created_at, u.display_name as actor_display_name from opportunity_change c left join app_user u on u.username=c.actor where c.opportunity_id=? order by c.id desc", id);
    }
    record FollowUp(@NotBlank @Size(max=2000) String content, @Size(max=1000) String nextPlan) {}
    @GetMapping("/{id}/follow-ups") List<Map<String,Object>> followUps(@PathVariable long id, Authentication auth) {
        find(id, auth);
        return db.queryForList("select f.id, f.content, f.next_plan, f.actor, f.created_at, u.display_name as actor_display_name from opportunity_follow_up f left join app_user u on u.username=f.actor where f.opportunity_id=? order by f.id desc", id);
    }
    @PostMapping("/{id}/follow-ups") @Transactional void addFollowUp(@PathVariable long id, @Valid @RequestBody FollowUp input, Authentication auth) {
        requireWrite(find(id, auth),auth);
        db.update("insert into opportunity_follow_up(opportunity_id,content,next_plan,actor) values(?,?,?,?)", id,input.content(),input.nextPlan(),auth.getName());
        db.update("insert into opportunity_change(opportunity_id,actor,details) values(?,?,?)",id,auth.getName(),"新增跟进："+input.content()+(input.nextPlan()==null || input.nextPlan().isBlank()?"":"；下一步："+input.nextPlan()));
        auditWrite(auth);
    }
    record Progress(@Size(max=300) String partner,@Size(max=2000) String overview,@Size(max=2000) String blockers,@Size(max=80) String progressStatus,@Size(max=100) String genericProjectCode,@NotNull Integer version) {}
    record Closure(@Size(max=80) String closureStatus,java.time.LocalDate closureDate,@Size(max=2000) String closureSummary,@NotNull Integer version) {}
    private void logField(long id, String actor, String label, Object before, Object after) {
        String a=java.util.Objects.toString(before, ""), b=java.util.Objects.toString(after, "");
        if (!a.equals(b)) db.update("insert into opportunity_change(opportunity_id,actor,details) values(?,?,?)",id,actor,label+"："+(b.isBlank()?"已清空":b));
    }
    @PutMapping("/{id}/progress") @Transactional Map<String,Object> progress(@PathVariable long id,@Valid @RequestBody Progress input,Authentication auth) {
        var old=find(id,auth); requireWrite(old,auth);
        int n=db.update("update opportunity set partner=?,overview=?,blockers=?,progress_status=?,generic_project_code=?,mobile_initial=false,version=version+1 where id=? and version=?",input.partner(),input.overview(),input.blockers(),input.progressStatus(),input.genericProjectCode(),id,input.version());
        if(n==0) throw new ResponseStatusException(HttpStatus.CONFLICT,"数据已被修改，请刷新");
        logField(id,auth.getName(),"合作伙伴",old.get("partner"),input.partner()); logField(id,auth.getName(),"项目概述",old.get("overview"),input.overview()); logField(id,auth.getName(),"卡点与等待事项",old.get("blockers"),input.blockers()); logField(id,auth.getName(),"推进状态",old.get("progress_status"),input.progressStatus()); logField(id,auth.getName(),"泛项目编码",old.get("generic_project_code"),input.genericProjectCode()); auditWrite(auth); return find(id,auth);
    }
    @PutMapping("/{id}/closure") @Transactional Map<String,Object> closure(@PathVariable long id,@Valid @RequestBody Closure input,Authentication auth) {
        var old=find(id,auth); requireWrite(old,auth);
        int n=db.update("update opportunity set closure_status=?,closure_date=?,closure_summary=?,version=version+1 where id=? and version=?",input.closureStatus(),input.closureDate(),input.closureSummary(),id,input.version());
        if(n==0) throw new ResponseStatusException(HttpStatus.CONFLICT,"数据已被修改，请刷新");
        logField(id,auth.getName(),"闭环状态",old.get("closure_status"),input.closureStatus()); logField(id,auth.getName(),"闭环时间",old.get("closure_date"),input.closureDate()); logField(id,auth.getName(),"项目成败总结",old.get("closure_summary"),input.closureSummary()); auditWrite(auth); return find(id,auth);
    }
    record MobileForm(@NotBlank @Size(max=200) String name, @NotBlank @Size(max=40) String industry,
                      @NotBlank @Size(max=2000) String overview) {}
    @PostMapping("/mobile") @Transactional Map<String,Object> createMobile(@Valid @RequestBody MobileForm input, Authentication auth) {
        String code="M-"+java.util.UUID.randomUUID().toString();
        var created=create(new Form(code,input.name().trim(),input.industry(),null,null,null,null,null,null,null,null,null,null,null,null),auth);
        long id=((Number)created.get("id")).longValue();
        db.update("update opportunity set overview=?,mobile_initial=true where id=?",input.overview().trim(),id);
        logField(id,auth.getName(),"项目概述",null,input.overview().trim());
        return find(id,auth);
    }
    @PostMapping @Transactional Map<String,Object> create(@Valid @RequestBody Form f, Authentication auth) {
        checkIndustry(auth,f.industry());
        try {
            db.update("insert into opportunity(code,name,industry,district,group_name,amount,owner) values(?,?,?,?,?,?,?)", f.code(),f.name(),f.industry(),f.district(),f.groupName(),f.amount(),auth.getName());
        } catch (DuplicateKeyException e) { throw new ResponseStatusException(HttpStatus.CONFLICT, "商机编号已存在"); }
        Long id=db.queryForObject("select id from opportunity where code=?",Long.class,f.code());
        saveInitialFields(id,f);
        db.update("insert into opportunity_change(opportunity_id,actor,details) values(?,?,?)",id,auth.getName(),"创建商机");
        var created=find(id,auth); var initialLabels=java.util.Map.ofEntries(java.util.Map.entry("code","商机编号"),java.util.Map.entry("name","商机名称"),java.util.Map.entry("industry","行业"),java.util.Map.entry("district","区县"),java.util.Map.entry("group_name","集团名称"),java.util.Map.entry("amount","商机金额"),java.util.Map.entry("category","项目分类"),java.util.Map.entry("purchase_method","采购方式"),java.util.Map.entry("tender_date","招标时间"),java.util.Map.entry("funding_source","资金来源"),java.util.Map.entry("competitor","竞对情况"),java.util.Map.entry("budget_score","客户预算评分"),java.util.Map.entry("relationship_score","客情评分"),java.util.Map.entry("urgency_score","迫切程度评分"));
        initialLabels.forEach((key,label)->logField(id,auth.getName(),label,null,created.get(key)));
        auditWrite(auth);
        return find(id,auth);
    }
    private void saveInitialFields(long id, Form f) {
        db.update("update opportunity set category=?,purchase_method=?,tender_date=?,funding_source=?,competitor=?,budget_score=?,relationship_score=?,urgency_score=? where id=?", f.category(),f.purchaseMethod(),f.tenderDate(),f.fundingSource(),f.competitor(),f.budgetScore(),f.relationshipScore(),f.urgencyScore(),id);
    }
    @PutMapping("/{id}") @Transactional Map<String,Object> update(@PathVariable long id, @Valid @RequestBody Form f, Authentication auth) {
        var old=find(id,auth); requireWrite(old,auth);
        checkIndustry(auth,f.industry());
        if (f.version()==null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少版本号");
        int n;
        try { n=db.update("update opportunity set code=?,name=?,industry=?,district=?,group_name=?,amount=?,version=version+1 where id=? and version=?",f.code(),f.name(),f.industry(),f.district(),f.groupName(),f.amount(),id,f.version()); }
        catch(DuplicateKeyException e) { throw new ResponseStatusException(HttpStatus.CONFLICT,"商机编号已存在"); }
        if(n==0) throw new ResponseStatusException(HttpStatus.CONFLICT,"数据已被修改，请刷新");
        saveInitialFields(id,f);
        var updated=find(id,auth);
        var labels=java.util.Map.ofEntries(java.util.Map.entry("code","商机编号"),java.util.Map.entry("name","商机名称"),java.util.Map.entry("industry","行业"),java.util.Map.entry("district","区县"),java.util.Map.entry("group_name","集团名称"),java.util.Map.entry("amount","商机金额"),java.util.Map.entry("category","项目分类"),java.util.Map.entry("purchase_method","采购方式"),java.util.Map.entry("tender_date","招标时间"),java.util.Map.entry("funding_source","资金来源"),java.util.Map.entry("competitor","竞对情况"),java.util.Map.entry("budget_score","客户预算评分"),java.util.Map.entry("relationship_score","客情评分"),java.util.Map.entry("urgency_score","迫切程度评分"));
        labels.forEach((key,label)->logField(id,auth.getName(),label,old.get(key),updated.get(key)));
        auditWrite(auth);
        return find(id,auth);
    }
}


