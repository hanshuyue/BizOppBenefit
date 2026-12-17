<template>
 <view class="overview">
  <view class="head"><view><view class="title">{{summary.allIndustries?'全部行业商机状态':'所属行业商机状态'}}</view><view class="sub">{{summary.allIndustries?'统计全部行业可见商机':'按账号已分配的行业统计'}}</view></view><view v-if="state==='ready' && hasScope" class="total"><text>{{summary.total}}</text> 项</view></view>
  <view v-if="!hasScope" class="empty">账号暂无已分配行业，暂无法统计。</view>
  <view v-else-if="state==='loading'" class="empty">正在加载商机数据…</view>
  <view v-else-if="state!=='ready'" class="empty">商机数据暂未加载成功，请稍后重试。</view>
  <template v-else>
   <view class="scope">{{summary.allIndustries?'全部行业':summary.industries.join('、')}}</view>
   <view v-if="summary.total" class="stack"><view v-for="item in items" :key="item.name" :style="{width:(summary.counts[item.name]/summary.total*100)+'%',background:item.color}"></view></view>
   <view v-else class="empty-chart">{{summary.allIndustries?'暂无商机':'所属行业暂无商机'}}</view>
   <view class="legend"><view v-for="item in visibleItems" :key="item.name" class="legend-item"><view class="dot" :style="{background:item.color}"></view><text>{{item.name}}</text><text class="count">{{summary.counts[item.name]}}</text></view></view>
  </template>
 </view>
</template>
<script>
import {industryStatusOverview} from '../common/industryStatus.js'
const items=[{name:'跟进',color:'#2878d8'},{name:'暂停',color:'#e7a544'},{name:'签约',color:'#36a67f'},{name:'终止',color:'#dd716e'},{name:'其他或未填写',color:'#9ba9ba'}]
export default {props:{rows:{type:Array,required:true},industries:{type:Array,default:()=>[]},state:{type:String,required:true},role:{type:String,default:''}},computed:{summary(){return industryStatusOverview(this.rows,this.industries,this.role)},hasScope(){return this.summary.allIndustries||this.summary.industries.length>0},items(){return items},visibleItems(){return items.filter(item=>item.name!=='其他或未填写'||this.summary.counts[item.name]>0)}}}
</script>
<style scoped>
.overview{background:#fff;border:1px solid #e9eff6;border-radius:18px;padding:18px;margin-top:16px;box-shadow:0 5px 18px rgba(32,65,102,.04)}.head{display:flex;justify-content:space-between;align-items:center;gap:12px}.title{font-size:16px;font-weight:700;color:#1b304a}.sub{font-size:12px;color:#8498ad;margin-top:5px}.total{font-size:12px;color:#8498ad;white-space:nowrap}.total text{font-size:22px;color:#1a426e;font-weight:700}.scope{font-size:12px;line-height:1.6;color:#617b94;margin-top:14px;overflow-wrap:anywhere}.stack{display:flex;height:11px;border-radius:8px;overflow:hidden;background:#edf2f7;margin-top:13px}.stack view{height:100%}.legend{display:flex;flex-wrap:wrap;gap:12px 14px;margin-top:15px}.legend-item{display:flex;align-items:center;gap:5px;font-size:12px;color:#60758a}.dot{width:7px;height:7px;border-radius:50%}.count{font-weight:700;color:#243d58}.empty,.empty-chart{color:#8799ac;font-size:12px;line-height:1.6;margin-top:16px}.empty-chart{padding:10px 0 0}
</style>
