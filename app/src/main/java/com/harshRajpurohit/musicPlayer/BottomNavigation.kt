package com.harshRajpurohit.musicPlayer
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.google.android.material.bottomnavigation.BottomNavigationView

class BottomNavigation: Fragment() {
    private lateinit var bottomNavigation: BottomNavigationView
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        val view = inflater.inflate(R.layout.fragment_bottom_navigation, container, false)
        bottomNavigation = view.findViewById(R.id.bottomNavigationView)
        bottomNavigation.setOnNavigationItemSelectedListener { item ->
            when(item.itemId){

                R.id.Menu_Musicas -> {
                    if(activity !is MainActivity) {
                        NavigationStateManager.selectedItemId = R.id.Menu_Musicas

                        val intent = Intent(activity, MainActivity::class.java)
                        intent.flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                        startActivity(intent)
                    }
                    true
                }

                R.id.Menu_Baixar -> {
                    if(activity !is BaixarMusicas){
                        NavigationStateManager.selectedItemId = R.id.Menu_Baixar

                        val intent = Intent(activity, BaixarMusicas::class.java)
                        intent.flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                        startActivity(intent)
                    }
                    true
                }

                else -> false
            }
        }
        return view
    }

    override fun onResume() {
        super.onResume()
        // Atualiza o item selecionado sempre que o fragmento se tornar visível
        bottomNavigation.selectedItemId = NavigationStateManager.selectedItemId
    }

    object NavigationStateManager {
        var selectedItemId: Int = R.id.Menu_Musicas
    }
}