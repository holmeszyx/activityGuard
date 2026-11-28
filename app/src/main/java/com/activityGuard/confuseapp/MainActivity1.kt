package com.activityGuard.confuseapp


import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.util.Log
import android.view.View
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.databinding.DataBindingUtil
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.activityGuard.confuseapp.databinding.ActivityMain1Binding
import com.activityGuard.model.Bean
import com.activityGuard.model.Bean1
import com.activityGuard.model.Bean2
import com.activityGuard.model.Bean3
import com.activityGuard.view.PlayView
import com.activityGuard.vm.MainViewModel
import com.ndk.model1.ModelActivity1
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity1 : AppCompatActivity() {
    val viewModel : MainViewModel  by viewModels()
    val TAG = "main:1"

    @SuppressLint("NewApi")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main1)
        val view = findViewById<View>(R.id.main)
        println("view -----1 " + view.tag)
        println("---" + Bean().toString() + Bean3().toString() + Bean2().toString())
        val binding =
            DataBindingUtil.setContentView<ActivityMain1Binding>(this, R.layout.activity_main1)
        binding.item = Bean(name ="aaaa")
        binding.item2 = "bbbbb"
        println("view -----2 " + binding.root.tag)

        binding.nameView2.setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java))
        }

        binding.nameView.setOnClickListener {
            sendBroadcast(Intent("com.activityguard.BST").setPackage(packageName))
            Log.d("broadcase", "send")
        }

        val playView = findViewById<PlayView>(R.id.playView)
        playView.setColor("9999")
        println("view -----3 " + playView.toString() +TestClass())
        changePlayView(playView)
        changePlayView2(playView,"aaaaa")

        playView.setOnClickListener {
            startActivity(Intent(this, ModelActivity1::class.java))
        }
        println("  viewModel  "+viewModel.sss)

        val intentFilter = IntentFilter("com.activityguard.BST")
        val innerReceiver = object : BroadcastReceiver() {
            override fun onReceive(
                context: Context?,
                intent: Intent?
            ) {

                Log.d("broadcase:inner", "onReceive: ${intent?.action}")
            }
        }

        val myRecv = MyBroadcase()
        val ctx = this

        runCatching {
            ctx.registerReceiver(innerReceiver, intentFilter, Context.RECEIVER_NOT_EXPORTED)
            lifecycle.addObserver(object : DefaultLifecycleObserver {
                override fun onDestroy(owner: LifecycleOwner) {
                    super.onDestroy(owner)
                    ctx.unregisterReceiver(innerReceiver)
                    Log.d(TAG, "onDestroy: unregister inner")
                }
            })
        }.onFailure {
            Log.e("broad", "wtf", it)
        }

        runCatching {
            ctx.registerReceiver(myRecv, intentFilter, Context.RECEIVER_NOT_EXPORTED)

            lifecycle.addObserver(object : DefaultLifecycleObserver {
                override fun onDestroy(owner: LifecycleOwner) {
                    super.onDestroy(owner)
                    ctx.unregisterReceiver(myRecv)
                    Log.d(TAG, "onDestroy: unregister my")
                }
            })
        }.onFailure {
            Log.e("broad", "wtf", it)
        }


    }

    fun changePlayView(playView:PlayView){
        playView.setColor("9999")
    }

    fun changePlayView2(playView:PlayView,ss:String):Bean3{
        playView.setColor("9999")
        return  Bean3("aaaa").apply {
            aaaaaaaaa(Bean1(ss))
        }
    }
}